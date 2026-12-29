import { describe, expect, it } from "vitest";
import {
  apnsEndpoint,
  buildApnsJwt,
  clearApnsJwtCache,
  hashPushToken,
  isValidApnsToken,
  sendApnsAlert,
} from "../src/apns";
import { b64uEncode } from "../src/crypto";
import { api, createRoom, newDevice, pair, post, sign } from "./helpers";

async function generatePkcs8P256Pem(): Promise<string> {
  const kp = (await crypto.subtle.generateKey(
    { name: "ECDSA", namedCurve: "P-256" },
    true,
    ["sign", "verify"],
  )) as CryptoKeyPair;
  const der = new Uint8Array(
    (await crypto.subtle.exportKey("pkcs8", kp.privateKey)) as ArrayBuffer,
  );
  let bin = "";
  for (const b of der) bin += String.fromCharCode(b);
  const b64 = btoa(bin);
  const lines = b64.match(/.{1,64}/g)?.join("\n") ?? b64;
  return `-----BEGIN PRIVATE KEY-----\n${lines}\n-----END PRIVATE KEY-----`;
}

describe("APNs helper", () => {
  it("validates hex APNs tokens", () => {
    expect(isValidApnsToken("aabbccdd".repeat(8))).toBe(true);
    expect(isValidApnsToken("AABBCCDD".repeat(8))).toBe(true);
    expect(isValidApnsToken("short")).toBe(false);
    expect(isValidApnsToken("a".repeat(63))).toBe(false);
    expect(isValidApnsToken("z".repeat(64))).toBe(false);
  });

  it("skips when secrets are unset", async () => {
    const res = await sendApnsAlert(
      {},
      { token: "aabbccdd".repeat(8), sandbox: true, updatedAt: 0 },
    );
    expect(res).toBe("skipped");
  });

  it("builds a cached ES256 JWT and sends a time-sensitive alert", async () => {
    clearApnsJwtCache();
    const pem = await generatePkcs8P256Pem();
    const env: Partial<Env> = {
      APNS_KEY_ID: "KEY1234567",
      APNS_TEAM_ID: "TEAM123456",
      APNS_PRIVATE_KEY: pem,
      APNS_BUNDLE_ID: "app.plainoss.babymonitor",
    };
    const nowSec = Math.floor(Date.now() / 1000);
    const jwt1 = await buildApnsJwt(
      {
        keyId: env.APNS_KEY_ID!,
        teamId: env.APNS_TEAM_ID!,
        privateKeyPem: pem,
        bundleId: env.APNS_BUNDLE_ID!,
        defaultSandbox: false,
      },
      nowSec,
    );
    const jwt2 = await buildApnsJwt(
      {
        keyId: env.APNS_KEY_ID!,
        teamId: env.APNS_TEAM_ID!,
        privateKeyPem: pem,
        bundleId: env.APNS_BUNDLE_ID!,
        defaultSandbox: false,
      },
      nowSec + 10,
    );
    expect(jwt1).toBe(jwt2);
    expect(jwt1.split(".")).toHaveLength(3);

    const token = "0123456789abcdef".repeat(4);
    let capturedUrl = "";
    let capturedHeaders = new Headers();
    let capturedBody: { aps?: Record<string, unknown> } = {};
    const result = await sendApnsAlert(
      env,
      { token, sandbox: true, updatedAt: 0 },
      async (input, init) => {
        capturedUrl = String(input);
        capturedHeaders = new Headers(init?.headers);
        capturedBody = JSON.parse(String(init?.body)) as {
          aps?: Record<string, unknown>;
        };
        return new Response("", { status: 200 });
      },
    );
    expect(result).toBe("sent");
    expect(capturedUrl).toBe(apnsEndpoint(token, true));
    expect(capturedHeaders.get("apns-push-type")).toBe("alert");
    expect(capturedHeaders.get("apns-priority")).toBe("10");
    expect(capturedHeaders.get("apns-topic")).toBe("app.plainoss.babymonitor");
    expect(capturedHeaders.get("authorization")).toBe(`bearer ${jwt1}`);
    expect(capturedBody.aps?.["interruption-level"]).toBe("time-sensitive");
  });

  it("reports unregistered on 410 or 400 BadDeviceToken", async () => {
    clearApnsJwtCache();
    const pem = await generatePkcs8P256Pem();
    const env: Partial<Env> = {
      APNS_KEY_ID: "KEY1234567",
      APNS_TEAM_ID: "TEAM123456",
      APNS_PRIVATE_KEY: pem,
    };
    const rec = { token: "deadbeef".repeat(8), sandbox: false, updatedAt: 0 };
    expect(
      await sendApnsAlert(
        env,
        rec,
        async () => new Response("", { status: 410 }),
      ),
    ).toBe("unregistered");
    expect(
      await sendApnsAlert(
        env,
        rec,
        async () =>
          new Response(JSON.stringify({ reason: "BadDeviceToken" }), {
            status: 400,
          }),
      ),
    ).toBe("unregistered");
  });
});

describe("POST/DELETE /v1/rooms/:roomId/push-token", () => {
  it("registers and clears an approved parent's APNs token and rejects baby role", async () => {
    const baby = await newDevice();
    const parent = await newDevice();
    const { roomId } = await createRoom(baby);
    await pair(baby, parent, roomId);

    const token = "abcdef0123456789".repeat(4);
    const tokenHash = await hashPushToken(token);
    const ts = Date.now();
    const nonce = b64uEncode(crypto.getRandomValues(new Uint8Array(16)));

    // Parent registers token.
    const parentSig = await sign(
      parent,
      `bm-push-v1|${roomId}|${parent.id}|${ts}|${nonce}|${tokenHash}`,
    );
    const okRes = await post(`/v1/rooms/${roomId}/push-token`, {
      deviceId: parent.id,
      token,
      sandbox: true,
      ts,
      nonce,
      sig: parentSig,
    });
    expect(okRes.status).toBe(200);

    // Baby cannot register a push token.
    const babyNonce = b64uEncode(crypto.getRandomValues(new Uint8Array(16)));
    const babySig = await sign(
      baby,
      `bm-push-v1|${roomId}|${baby.id}|${ts}|${babyNonce}|${tokenHash}`,
    );
    const forbidRes = await post(`/v1/rooms/${roomId}/push-token`, {
      deviceId: baby.id,
      token,
      sandbox: false,
      ts,
      nonce: babyNonce,
      sig: babySig,
    });
    expect(forbidRes.status).toBe(403);

    // Parent clears token.
    const delNonce = b64uEncode(crypto.getRandomValues(new Uint8Array(16)));
    const delSig = await sign(
      parent,
      `bm-push-v1|${roomId}|${parent.id}|${ts}|${delNonce}|`,
    );
    const delRes = await api(`/v1/rooms/${roomId}/push-token`, {
      method: "DELETE",
      headers: {
        "x-bm-device": parent.id,
        "x-bm-ts": String(ts),
        "x-bm-nonce": delNonce,
        "x-bm-sig": delSig,
      },
    });
    expect(delRes.status).toBe(200);
  });
});
