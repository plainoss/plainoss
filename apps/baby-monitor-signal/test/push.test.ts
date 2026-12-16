import { runDurableObjectAlarm, runInDurableObject } from "cloudflare:test";
import { beforeEach, describe, expect, it } from "vitest";
import {
  APNS_JWT_TTL_S,
  buildApnsPayload,
  getApnsJwt,
  resetApnsJwtCache,
  sendApnsPush,
  type ApnsConfig,
} from "../src/apns";
import { b64uDecode, utf8 } from "../src/crypto";
import type { Room } from "../src/room";
import {
  api,
  approve,
  connect,
  invite,
  join,
  json,
  newDevice,
  newPairing,
  randomB64u,
  roomStub,
  setupRoom,
  sign,
  unpair,
} from "./helpers";

async function generateTestApnsConfig(): Promise<{
  config: ApnsConfig;
  publicKey: CryptoKey;
}> {
  const pair = (await crypto.subtle.generateKey(
    { name: "ECDSA", namedCurve: "P-256" },
    true,
    ["sign", "verify"],
  )) as CryptoKeyPair;
  const pkcs8 = new Uint8Array(
    (await crypto.subtle.exportKey("pkcs8", pair.privateKey)) as ArrayBuffer,
  );
  let bin = "";
  for (const b of pkcs8) bin += String.fromCharCode(b);
  const pem = `-----BEGIN PRIVATE KEY-----\n${btoa(bin)}\n-----END PRIVATE KEY-----`;
  return {
    config: {
      privateKey: pem,
      keyId: "KEYID12345",
      teamId: "TEAMID1234",
      bundleId: "app.plainoss.babymonitor",
    },
    publicKey: pair.publicKey,
  };
}

async function putPush(
  roomId: string,
  device: Awaited<ReturnType<typeof newDevice>>,
  token: string,
  sandbox: boolean,
  armed: boolean,
  ts = Date.now(),
  nonce = randomB64u(16),
): Promise<Response> {
  const sig = await sign(
    device,
    `bm-push-v1|${roomId}|${device.id}|${ts}|${nonce}|${token}|${sandbox ? 1 : 0}|${armed ? 1 : 0}`,
  );
  return api(`/v1/rooms/${roomId}/devices/${device.id}/push`, {
    method: "PUT",
    headers: { "content-type": "application/json" },
    body: JSON.stringify({ token, sandbox, armed, ts, nonce, sig }),
  });
}

async function deletePush(
  roomId: string,
  device: Awaited<ReturnType<typeof newDevice>>,
  ts = Date.now(),
  nonce = randomB64u(16),
): Promise<Response> {
  const sig = await sign(
    device,
    `bm-push-delete-v1|${roomId}|${device.id}|${ts}|${nonce}`,
  );
  return api(`/v1/rooms/${roomId}/devices/${device.id}/push`, {
    method: "DELETE",
    headers: {
      "x-bm-device": device.id,
      "x-bm-ts": String(ts),
      "x-bm-nonce": nonce,
      "x-bm-sig": sig,
    },
  });
}

describe("APNs JWT & payload", () => {
  beforeEach(() => {
    resetApnsJwtCache();
  });

  it("signs an ES256 JWT verifiable with WebCrypto and caches it for ~50 min", async () => {
    const { config, publicKey } = await generateTestApnsConfig();
    const t0 = 1_700_000_000_000;
    const jwt1 = await getApnsJwt(config, t0);
    const jwt2 = await getApnsJwt(config, t0 + (APNS_JWT_TTL_S - 10) * 1000);
    expect(jwt2).toBe(jwt1);

    const jwt3 = await getApnsJwt(config, t0 + APNS_JWT_TTL_S * 1000);
    expect(jwt3).not.toBe(jwt1);

    const parts = jwt1.split(".");
    expect(parts).toHaveLength(3);
    const header = JSON.parse(new TextDecoder().decode(b64uDecode(parts[0]!)!));
    const claims = JSON.parse(new TextDecoder().decode(b64uDecode(parts[1]!)!));
    expect(header).toEqual({ alg: "ES256", kid: config.keyId });
    expect(claims).toEqual({ iss: config.teamId, iat: Math.floor(t0 / 1000) });

    const sigBytes = b64uDecode(parts[2]!, 64)!;
    const ok = await crypto.subtle.verify(
      { name: "ECDSA", hash: "SHA-256" },
      publicKey,
      sigBytes,
      utf8(`${parts[0]}.${parts[1]}`),
    );
    expect(ok).toBe(true);
  });

  it("routes sandbox vs production APNs host with zero-PII loc-key payload", async () => {
    const { config } = await generateTestApnsConfig();
    const calls: {
      url: string;
      headers: Record<string, string>;
      body: string;
    }[] = [];
    const mockFetch = async (input: RequestInfo | URL, init?: RequestInit) => {
      calls.push({
        url: String(input),
        headers: Object.fromEntries(new Headers(init?.headers).entries()),
        body: String(init?.body ?? ""),
      });
      return new Response(null, { status: 200 });
    };

    const resProd = await sendApnsPush(
      config,
      {
        token: "prodtoken12345678",
        sandbox: false,
        kind: "alert",
        roomId: "room1",
      },
      mockFetch,
    );
    expect(resProd).toEqual({ ok: true, status: 200, invalidToken: false });

    const resSandbox = await sendApnsPush(
      config,
      {
        token: "sandtoken12345678",
        sandbox: true,
        kind: "connection_lost",
        roomId: "room1",
      },
      mockFetch,
    );
    expect(resSandbox).toEqual({ ok: true, status: 200, invalidToken: false });

    expect(calls[0]!.url).toBe(
      "https://api.push.apple.com/3/device/prodtoken12345678",
    );
    expect(calls[1]!.url).toBe(
      "https://api.sandbox.push.apple.com/3/device/sandtoken12345678",
    );
    expect(calls[0]!.headers["apns-topic"]).toBe("app.plainoss.babymonitor");
    expect(calls[0]!.headers["apns-push-type"]).toBe("alert");
    expect(calls[0]!.headers["apns-priority"]).toBe("10");

    const p0 = JSON.parse(calls[0]!.body);
    expect(p0).toEqual(JSON.parse(buildApnsPayload("alert", "room1")));
    expect(p0.aps.alert).toEqual({
      "title-loc-key": "alert_sound",
      "loc-key": "alert_body",
    });
    expect(p0.aps.sound).toBe("alarm.caf");
    expect(p0.aps["interruption-level"]).toBe("time-sensitive");

    const p1 = JSON.parse(calls[1]!.body);
    expect(p1.aps.alert).toEqual({
      "title-loc-key": "lost_title",
      "loc-key": "lost_body",
    });
  });
});

describe("Universal Links AASA endpoint", () => {
  it("serves /.well-known/apple-app-site-association", async () => {
    const res = await api("/.well-known/apple-app-site-association", {
      method: "GET",
    });
    expect(res.status).toBe(200);
    expect(res.headers.get("content-type")).toContain("application/json");
    const body = await json<{
      applinks: {
        details: { appIDs: string[]; components: { "/": string }[] }[];
      };
    }>(res);
    expect(
      body.applinks.details[0]!.components.some((c) => c["/"] === "/p"),
    ).toBe(true);
  });
});

describe("Room push_tokens & APNs triggers", () => {
  beforeEach(() => {
    resetApnsJwtCache();
  });

  it("registers, updates, deletes push tokens and cleans up on remove/re-pair/APNs 410", async () => {
    const { roomId, baby, parents } = await setupRoom(2);
    const parent1 = parents[0]!;
    const parent2 = parents[1]!;

    // Baby cannot register a push token
    expect(
      (await putPush(roomId, baby, "babytoken12345678", false, true)).status,
    ).toBe(403);

    // Parent 1 registers armed sandbox token
    expect(
      (await putPush(roomId, parent1, "parent1token123456", true, true)).status,
    ).toBe(200);
    // Parent 2 registers armed prod token
    expect(
      (await putPush(roomId, parent2, "parent2token123456", false, true))
        .status,
    ).toBe(200);

    // Configure mock APNs on Room DO and send an alert from baby to parent1 (410) and parent2 (200)
    const { config } = await generateTestApnsConfig();
    const sentUrls: string[] = [];
    await runInDurableObject(roomStub(roomId), (instance: Room) => {
      instance.apns = config;
      instance.apnsFetch = async (input) => {
        const url = String(input);
        sentUrls.push(url);
        if (url.includes("parent1token123456")) {
          return new Response(JSON.stringify({ reason: "Unregistered" }), {
            status: 410,
          });
        }
        return new Response(null, { status: 200 });
      };
    });

    const { sock: babyWs } = await connect(baby, roomId);
    babyWs.send({ t: "alert", to: parent1.id, box: "" });
    babyWs.send({ t: "alert", to: parent2.id, box: "sealed" });
    await new Promise((r) => setTimeout(r, 50));

    expect(
      sentUrls.some((u) =>
        u.includes("api.sandbox.push.apple.com/3/device/parent1token123456"),
      ),
    ).toBe(true);
    expect(
      sentUrls.some((u) =>
        u.includes("api.push.apple.com/3/device/parent2token123456"),
      ),
    ).toBe(true);

    // Parent1's 410 token should have been deleted; parent2 remains
    await runInDurableObject(roomStub(roomId), (_instance: Room, state) => {
      const rows = state.storage.sql
        .exec<{ deviceId: string }>("SELECT deviceId FROM push_tokens")
        .toArray();
      expect(rows.map((r) => r.deviceId)).toEqual([parent2.id]);
    });

    // Re-register parent1, then unpair parent2 -> parent2 token removed
    expect(
      (await putPush(roomId, parent1, "parent1newtoken1234", false, true))
        .status,
    ).toBe(200);
    expect((await unpair(baby, roomId, parent2.id)).status).toBe(204);
    await runInDurableObject(roomStub(roomId), (_instance: Room, state) => {
      const rows = state.storage.sql
        .exec<{ deviceId: string }>("SELECT deviceId FROM push_tokens")
        .toArray();
      expect(rows.map((r) => r.deviceId)).toEqual([parent1.id]);
    });

    // Re-pair join removes old push token for parent1
    const p = await newPairing();
    expect((await invite(baby, roomId, p)).status).toBe(201);
    expect((await join(parent1, roomId, p.claimToken)).status).toBe(202);
    expect((await approve(baby, roomId, parent1)).status).toBe(201);
    await runInDurableObject(roomStub(roomId), (_instance: Room, state) => {
      const rows = state.storage.sql
        .exec<{ deviceId: string }>("SELECT deviceId FROM push_tokens")
        .toArray();
      expect(rows).toEqual([]);
    });

    babyWs.close();
  });

  it("DELETE .../push removes token", async () => {
    const { roomId, parents } = await setupRoom(1);
    const parent = parents[0]!;
    expect(
      (await putPush(roomId, parent, "parenttoken123456", false, true)).status,
    ).toBe(200);
    expect((await deletePush(roomId, parent)).status).toBe(204);
    await runInDurableObject(roomStub(roomId), (_instance: Room, state) => {
      const rows = state.storage.sql
        .exec<{ deviceId: string }>("SELECT deviceId FROM push_tokens")
        .toArray();
      expect(rows).toEqual([]);
    });
  });

  it("DO liveness alarm detects dead nursery and pushes connection_lost to armed parents", async () => {
    const { roomId, baby, parents } = await setupRoom(1);
    const parent = parents[0]!;
    const { config } = await generateTestApnsConfig();
    const pushedPayloads: string[] = [];

    await runInDurableObject(roomStub(roomId), (instance: Room) => {
      instance.livenessMs = 20;
      instance.apns = config;
      instance.apnsFetch = async (_input, init) => {
        pushedPayloads.push(String(init?.body ?? ""));
        return new Response(null, { status: 200 });
      };
    });

    const { sock: babyWs } = await connect(baby, roomId);
    expect(
      (await putPush(roomId, parent, "armedtoken12345678", false, true)).status,
    ).toBe(200);

    // Wait past livenessMs so baby socket goes stale, then fire DO alarm
    await new Promise((r) => setTimeout(r, 40));
    await runDurableObjectAlarm(roomStub(roomId));

    expect(pushedPayloads).toHaveLength(1);
    const payload = JSON.parse(pushedPayloads[0]!);
    expect(payload.kind).toBe("connection_lost");
    expect(payload.aps.alert).toEqual({
      "title-loc-key": "lost_title",
      "loc-key": "lost_body",
    });

    // Second alarm must not duplicate connection_lost
    await runDurableObjectAlarm(roomStub(roomId));
    expect(pushedPayloads).toHaveLength(1);

    babyWs.close();
  });
});
