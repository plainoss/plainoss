import { runDurableObjectAlarm, runInDurableObject } from "cloudflare:test";
import { describe, expect, it } from "vitest";
import type { Room } from "../src/room";
import {
  api,
  approve,
  connect,
  createRoom,
  createRoomRequest,
  invite,
  join,
  joinRequest,
  joinWaiting,
  listDevices,
  json,
  newDevice,
  newPairing,
  post,
  randomB64u,
  roomStub,
  setupRoom,
  sign,
  unpair,
  wsUpgrade,
  wsUrl,
} from "./helpers";

describe("health and routing", () => {
  it("GET /v1/health", async () => {
    const res = await api("/v1/health");
    expect(res.status).toBe(200);
    const body = await json(res);
    expect(body.ok).toBe(true);
    expect(typeof body.version).toBe("string");
    expect(typeof body.serverTime).toBe("number");
  });

  it("serves the pairing landing page with strict security headers", async () => {
    for (const path of ["/", "/p", "/privacy"]) {
      const res = await api(path, { method: "GET" });
      expect(res.status).toBe(200);
      const h = res.headers;
      expect(h.get("content-type")).toContain("text/html");
      expect(h.get("content-security-policy")).toContain("default-src 'none'");
      expect(h.get("content-security-policy")).toContain(
        "frame-ancestors 'none'",
      );
      expect(h.get("strict-transport-security")).toContain("max-age=");
      expect(h.get("x-content-type-options")).toBe("nosniff");
      expect(h.get("x-frame-options")).toBe("DENY");
      expect(h.get("referrer-policy")).toBe("no-referrer");
      expect(h.get("access-control-allow-origin")).toBeNull();
    }
    expect(await (await api("/p")).text()).toContain(
      "Open Baby Monitor to pair",
    );
    expect(await (await api("/privacy")).text()).toContain(
      "Baby Monitor privacy policy",
    );
  });

  it("API answers are nosniff, not cached and never CORS", async () => {
    const res = await api("/v1/health");
    expect(res.headers.get("x-content-type-options")).toBe("nosniff");
    expect(res.headers.get("cache-control")).toBe("no-store");
    expect(res.headers.get("access-control-allow-origin")).toBeNull();
    const preflight = await api("/v1/rooms", { method: "OPTIONS" });
    expect(preflight.status).toBe(404);
    expect(preflight.headers.get("access-control-allow-origin")).toBeNull();
  });

  it("a plain GET on an unknown room's socket URL says unpaired, so clients can detect unpairing", async () => {
    const q = `device=${randomB64u(16)}&ts=${Date.now()}&nonce=${randomB64u(16)}&sig=${randomB64u(64)}&listening=1`;
    const res = await api(`/v1/rooms/${randomB64u(16)}/ws?${q}`, {
      method: "GET",
    });
    expect(res.status).toBe(401);
    expect(await json(res)).toMatchObject({ error: "unpaired" });
  });

  it("unknown endpoints and methods are 404 JSON errors", async () => {
    for (const [path, method] of [
      ["/nope", "GET"],
      ["/", "POST"],
      ["/v1/health", "POST"],
      ["/v1/rooms", "GET"],
      [`/v1/rooms/${randomB64u(16)}/invites`, "POST"],
      [`/v1/rooms/${randomB64u(16)}/nope`, "POST"],
    ] as const) {
      const res = await api(path, { method });
      expect(res.status, `${method} ${path}`).toBe(404);
      expect(await json(res)).toMatchObject({ error: "not_found" });
    }
  });

  it("rejects malformed room ids in the path", async () => {
    const res = await post("/v1/rooms/not-a-room/join", {});
    expect(res.status).toBe(400);
    expect(await json(res)).toMatchObject({ error: "bad_request" });
  });

  it("requires a JSON content type (so browsers must preflight, which is never granted)", async () => {
    const baby = await newDevice();
    const body = await createRoomRequest(
      baby,
      randomB64u(16),
      await newPairing(),
    );
    for (const type of [
      undefined,
      "text/plain",
      "application/x-www-form-urlencoded",
    ]) {
      const res = await api("/v1/rooms", {
        method: "POST",
        headers: type ? { "content-type": type } : {},
        body: JSON.stringify(body),
      });
      expect(res.status, String(type)).toBe(415);
      expect(await json(res)).toMatchObject({
        error: "unsupported_media_type",
      });
    }
    const ok = await post("/v1/rooms", body, {
      "content-type": "application/json; charset=utf-8",
    });
    expect(ok.status).toBe(201);
  });
});

describe("POST /v1/rooms", () => {
  it("creates a room with its first invite", async () => {
    const baby = await newDevice("Nursery");
    const before = Date.now();
    const { roomId, res } = await createRoom(baby);
    expect(res.status).toBe(201);
    const body = await json<{ roomId: string; expiresAt: number }>(res);
    expect(body.roomId).toBe(roomId);
    expect(body.expiresAt).toBeGreaterThanOrEqual(before + 10 * 60_000);
    expect(body.expiresAt).toBeLessThanOrEqual(Date.now() + 10 * 60_000);
  });

  it("opens more invites in an existing room, for its baby device only", async () => {
    const { roomId, baby, parents } = await setupRoom(1);
    expect((await invite(baby, roomId, await newPairing())).status).toBe(201);
    for (const other of [
      await newDevice(),
      { ...(await newDevice()), id: baby.id },
      parents[0]!,
    ]) {
      const res = await invite(other, roomId, await newPairing());
      expect(res.status).toBe(409);
      expect(await json(res)).toMatchObject({ error: "conflict" });
    }
  });

  it("refuses a replayed request (nonce)", async () => {
    const baby = await newDevice();
    const roomId = randomB64u(16);
    const body = await createRoomRequest(baby, roomId, await newPairing());
    expect((await post("/v1/rooms", body)).status).toBe(201);
    const again = await post("/v1/rooms", body);
    expect(again.status).toBe(401);
    expect(await json(again)).toMatchObject({ error: "unauthorized" });
  });

  it("rejects a bad signature with 401", async () => {
    const baby = await newDevice();
    const body = await createRoomRequest(
      baby,
      randomB64u(16),
      await newPairing(),
    );
    body.sig = await sign(baby, "something else");
    const res = await post("/v1/rooms", body);
    expect(res.status).toBe(401);
    expect(await json(res)).toMatchObject({ error: "unauthorized" });
  });

  it("rejects clock skew beyond 5 minutes with 401 and the server time", async () => {
    const baby = await newDevice();
    const res = await post(
      "/v1/rooms",
      await createRoomRequest(
        baby,
        randomB64u(16),
        await newPairing(),
        Date.now() - 6 * 60_000,
      ),
    );
    expect(res.status).toBe(401);
    const body = await json(res);
    expect(body.error).toBe("unauthorized");
    expect(typeof body.serverTime).toBe("number");
    const ok = await post(
      "/v1/rooms",
      await createRoomRequest(
        baby,
        randomB64u(16),
        await newPairing(),
        Date.now() + 4 * 60_000,
      ),
    );
    expect(ok.status).toBe(201);
  });

  it("validates the body", async () => {
    const baby = await newDevice();
    const good = await createRoomRequest(
      baby,
      randomB64u(16),
      await newPairing(),
    );
    const cases: [string, unknown][] = [
      ["not an object", [1, 2]],
      ["short roomId", { ...good, roomId: "abc" }],
      ["padded roomId", { ...good, roomId: good.roomId + "==" }],
      ["missing device", { ...good, device: undefined }],
      [
        "short pub",
        { ...good, device: { ...good.device, pub: randomB64u(33) } },
      ],
      ["empty name", { ...good, device: { ...good.device, name: "  " } }],
      [
        "long name",
        { ...good, device: { ...good.device, name: "x".repeat(65) } },
      ],
      [
        "control char in name",
        { ...good, device: { ...good.device, name: "a\nb" } },
      ],
      ["claimToken length", { ...good, claimToken: randomB64u(16) }],
      ["ts not a number", { ...good, ts: "soon" }],
      ["ts fractional", { ...good, ts: 1.5 }],
      ["missing nonce", { ...good, nonce: undefined }],
      ["sig length", { ...good, sig: randomB64u(70) }],
    ];
    for (const [label, body] of cases) {
      const res = await post("/v1/rooms", body);
      expect(res.status, label).toBe(400);
      expect(await json(res), label).toMatchObject({ error: "bad_request" });
    }
  });

  it("rejects invalid JSON with 400 and large bodies with 413", async () => {
    expect((await post("/v1/rooms", "{not json")).status).toBe(400);
    const res = await post(
      "/v1/rooms",
      JSON.stringify({ pad: "x".repeat(9000) }),
    );
    expect(res.status).toBe(413);
    expect(await json(res)).toMatchObject({ error: "too_large" });
  });

  it("rejects a not-on-curve public key (signature cannot verify)", async () => {
    const baby = await newDevice();
    const body = await createRoomRequest(
      baby,
      randomB64u(16),
      await newPairing(),
    );
    body.device.pub = "BA" + "A".repeat(85);
    expect([400, 401]).toContain((await post("/v1/rooms", body)).status);
  });

  it("keeps at most 3 open invites, dropping the oldest", async () => {
    const { roomId, baby } = await setupRoom(0);
    const pairings = [];
    for (let i = 0; i < 4; i++) {
      const p = await newPairing();
      pairings.push(p);
      expect((await invite(baby, roomId, p)).status).toBe(201);
      await new Promise((r) => setTimeout(r, 2));
    }
    // The create invite and pairings[0] are gone, 1..3 are open.
    expect(
      (await join(await newDevice(), roomId, pairings[0]!.claimToken)).status,
    ).toBe(404);
    for (const p of pairings.slice(1)) {
      expect((await join(await newDevice(), roomId, p.claimToken)).status).toBe(
        202,
      );
    }
  });
});

describe("POST /v1/rooms/:roomId/join", () => {
  it("makes the device wait for approval; it learns nothing about the room", async () => {
    const baby = await newDevice("Nursery");
    const { roomId, pairing } = await createRoom(baby);
    const parent = await newDevice("Mum");
    const before = Date.now();
    const res = await join(parent, roomId, pairing.claimToken);
    expect(res.status).toBe(202);
    const body = await json<{ pending: boolean; expiresAt: number }>(res);
    expect(body).toEqual({ pending: true, expiresAt: expect.any(Number) });
    expect(body.expiresAt).toBeGreaterThanOrEqual(before + 10 * 60_000);
    // Waiting: it may ask how it stands, but not connect.
    const look = await listDevices(parent, roomId);
    expect(look.status).toBe(202);
    expect(await json(look)).toEqual({
      pending: true,
      expiresAt: body.expiresAt,
    });
    const ws = await wsUpgrade(await wsUrl(parent, roomId));
    expect(ws.status).toBe(401);
    expect(await json(ws)).toMatchObject({ error: "unpaired" });
  });

  it("consumes the invite", async () => {
    const baby = await newDevice();
    const { roomId, pairing } = await createRoom(baby);
    expect(
      (await join(await newDevice(), roomId, pairing.claimToken)).status,
    ).toBe(202);
    const second = await join(await newDevice(), roomId, pairing.claimToken);
    expect(second.status).toBe(404);
    expect(await json(second)).toMatchObject({ error: "not_found" });
  });

  it("a retry of the same join gets the same answer; another key for a waiting id is refused", async () => {
    const baby = await newDevice();
    const { roomId, pairing } = await createRoom(baby);
    const parent = await newDevice();
    const first = await json(await join(parent, roomId, pairing.claimToken));
    const retry = await join(parent, roomId, pairing.claimToken);
    expect(retry.status).toBe(202);
    expect(await json(retry)).toEqual(first);
    const impostor = { ...(await newDevice()), id: parent.id };
    const p = await newPairing();
    await invite(baby, roomId, p);
    expect((await join(impostor, roomId, p.claimToken)).status).toBe(409);
  });

  it("returns 410 for an expired invite", async () => {
    const baby = await newDevice();
    const { roomId, pairing } = await createRoom(baby);
    await runInDurableObject(roomStub(roomId), (_i: Room, state) => {
      state.storage.sql.exec(
        "UPDATE invites SET expiresAt = ?",
        Date.now() - 1,
      );
    });
    const res = await join(await newDevice(), roomId, pairing.claimToken);
    expect(res.status).toBe(410);
    expect(await json(res)).toMatchObject({ error: "expired" });
  });

  it("returns 409 room_full beyond 5 parents, counting those waiting", async () => {
    const { roomId, baby } = await setupRoom(4);
    expect((await joinWaiting(baby, await newDevice(), roomId)).status).toBe(
      202,
    );
    const p = await newPairing();
    await invite(baby, roomId, p);
    const res = await join(await newDevice(), roomId, p.claimToken);
    expect(res.status).toBe(409);
    expect(await json(res)).toMatchObject({ error: "room_full" });
  });

  it("at most 3 phones wait at once", async () => {
    const { roomId, baby } = await setupRoom(0);
    for (let i = 0; i < 3; i++)
      expect((await joinWaiting(baby, await newDevice(), roomId)).status).toBe(
        202,
      );
    expect((await joinWaiting(baby, await newDevice(), roomId)).status).toBe(
      409,
    );
  });

  it("a paired device can't join again: its key can't be replaced", async () => {
    const { roomId, baby, parents } = await setupRoom(1);
    const old = parents[0]!;
    const fresh = { ...(await newDevice("Renamed")), id: old.id };
    const res = await joinWaiting(baby, fresh, roomId);
    expect(res.status).toBe(409);
    expect(await json(res)).toMatchObject({ error: "conflict" });
    expect((await listDevices(old, roomId)).status).toBe(200);
    expect((await listDevices(fresh, roomId)).status).toBe(401);
  });

  it("a paired parent that lost its pairing asks again with its own key, and is approved like a new phone", async () => {
    const { roomId, baby, parents } = await setupRoom(1);
    const parent = parents[0]!;
    type Listed = { devices: { id: string; pairedAt: number }[] };
    const pairedAt = async () =>
      (await json<Listed>(await listDevices(baby, roomId))).devices.find(
        (d) => d.id === parent.id,
      )?.pairedAt;
    const before = (await pairedAt())!;
    await new Promise((r) => setTimeout(r, 5));
    const res = await joinWaiting(baby, parent, roomId);
    expect(res.status).toBe(202);
    expect(await json(res)).toMatchObject({ pending: true });
    // Out of the room until the baby phone allows it again.
    expect((await listDevices(parent, roomId)).status).toBe(202);
    expect((await approve(baby, roomId, parent)).status).toBe(201);
    // Paired again now, so the baby phone's pairing screen can tell.
    expect(await pairedAt()).toBeGreaterThan(before);
  });

  it("a returning parent turned away for too many waiting phones stays in the room", async () => {
    const { roomId, baby, parents } = await setupRoom(1);
    for (let i = 0; i < 3; i++)
      expect((await joinWaiting(baby, await newDevice(), roomId)).status).toBe(
        202,
      );
    expect((await joinWaiting(baby, parents[0]!, roomId)).status).toBe(409);
    expect((await listDevices(parents[0]!, roomId)).status).toBe(200);
  });

  it("a member's join with a dead invite changes nothing", async () => {
    const { roomId, parents } = await setupRoom(1);
    const parent = parents[0]!;
    expect(
      (await join(parent, roomId, (await newPairing()).claimToken)).status,
    ).toBe(409);
    expect((await listDevices(parent, roomId)).status).toBe(200);
  });

  it("the baby device cannot join as a parent", async () => {
    const baby = await newDevice();
    const { roomId } = await createRoom(baby);
    const p = await newPairing();
    await invite(baby, roomId, p);
    expect((await join(baby, roomId, p.claimToken)).status).toBe(409);
  });

  it("checks room, skew, signature and nonce, without using up the invite", async () => {
    const baby = await newDevice();
    const { roomId, pairing } = await createRoom(baby);
    const parent = await newDevice();
    const unknown = await join(parent, randomB64u(16), pairing.claimToken);
    expect(unknown.status).toBe(404);
    expect(
      (await join(parent, roomId, pairing.claimToken, Date.now() + 6 * 60_000))
        .status,
    ).toBe(401);
    const body = await joinRequest(parent, roomId, pairing.claimToken);
    const forged = { ...body, sig: await sign(parent, "nope") };
    expect((await post(`/v1/rooms/${roomId}/join`, forged)).status).toBe(401);
    // The proof is signed too.
    expect(
      (
        await post(`/v1/rooms/${roomId}/join`, {
          ...body,
          proof: randomB64u(32),
        })
      ).status,
    ).toBe(401);
    expect((await post(`/v1/rooms/${roomId}/join`, body)).status).toBe(202);
    const replay = await post(`/v1/rooms/${roomId}/join`, body);
    expect(replay.status).toBe(401);
    expect(await json(replay)).toMatchObject({ message: "nonce already used" });
  });
});

describe("approval", () => {
  it("the baby phone sees who waits (with the proof), in welcome and as it changes", async () => {
    const { roomId, baby } = await setupRoom(0);
    const parent = await newDevice("Dad");
    const p = await newPairing();
    await invite(baby, roomId, p);
    const body = await joinRequest(parent, roomId, p.claimToken);
    expect((await post(`/v1/rooms/${roomId}/join`, body)).status).toBe(202);
    const { sock, welcome } = await connect(baby, roomId);
    expect(welcome.pending).toEqual([
      {
        id: parent.id,
        name: "Dad",
        pub: parent.pub,
        proof: body.proof,
        expiresAt: expect.any(Number),
      },
    ]);
    const other = await newDevice("Gran");
    expect((await joinWaiting(baby, other, roomId)).status).toBe(202);
    const update = await sock.nextOfType<{ devices: { id: string }[] }>(
      "pending",
    );
    expect(update.devices.map((d) => d.id)).toEqual([parent.id, other.id]);
    sock.close();
  });

  it("parents never see who waits", async () => {
    const { roomId, baby, parents } = await setupRoom(1);
    const { sock, welcome } = await connect(parents[0]!, roomId);
    expect(welcome.pending).toBeUndefined();
    await joinWaiting(baby, await newDevice(), roomId);
    await sock.expectNone((m) => typeof m === "object" && m.t === "pending");
    sock.close();
  });

  it("approving admits the device and tells everyone", async () => {
    const { roomId, baby } = await setupRoom(0);
    const { sock } = await connect(baby, roomId);
    const parent = await newDevice("Dad");
    expect((await joinWaiting(baby, parent, roomId)).status).toBe(202);
    await sock.nextOfType("pending");
    const res = await approve(baby, roomId, parent);
    expect(res.status).toBe(201);
    const msg = await sock.nextOfType<{ devices: unknown[] }>("devices");
    expect(msg.devices).toEqual([
      {
        id: baby.id,
        role: "baby",
        name: "Nursery",
        pairedAt: expect.any(Number),
        online: true,
        listening: true,
      },
      {
        id: parent.id,
        role: "parent",
        name: "Dad",
        pairedAt: expect.any(Number),
        online: false,
        listening: false,
        lastSeen: expect.any(Number),
        stopped: false,
      },
    ]);
    expect(
      (await sock.nextOfType<{ devices: unknown[] }>("pending")).devices,
    ).toEqual([]);
    expect((await listDevices(parent, roomId)).status).toBe(200);
    const parentSock = await connect(parent, roomId);
    parentSock.sock.close();
    sock.close();
  });

  it("only the baby approves, exactly the key that waits, and only once", async () => {
    const { roomId, baby, parents } = await setupRoom(1);
    const waiting = await newDevice();
    await joinWaiting(baby, waiting, roomId);
    expect((await approve(parents[0]!, roomId, waiting)).status).toBe(403);
    expect((await approve(await newDevice(), roomId, waiting)).status).toBe(
      401,
    );
    const other = await newDevice();
    const wrongKey = await approve(
      baby,
      roomId,
      waiting,
      Date.now(),
      randomB64u(16),
      other.pub,
    );
    expect(wrongKey.status).toBe(409);
    expect((await approve(baby, roomId, waiting)).status).toBe(201);
    expect((await approve(baby, roomId, waiting)).status).toBe(404);
    expect((await approve(baby, roomId, await newDevice())).status).toBe(404);
  });

  it("deny: the baby removes the waiting device, which then reads as unpaired", async () => {
    const { roomId, baby } = await setupRoom(0);
    const waiting = await newDevice();
    await joinWaiting(baby, waiting, roomId);
    expect((await unpair(baby, roomId, waiting.id)).status).toBe(204);
    const look = await listDevices(waiting, roomId);
    expect(look.status).toBe(401);
    expect(await json(look)).toMatchObject({ error: "unpaired" });
    expect((await approve(baby, roomId, waiting)).status).toBe(404);
  });

  it("a waiting device may withdraw itself", async () => {
    const { roomId, baby } = await setupRoom(0);
    const waiting = await newDevice();
    await joinWaiting(baby, waiting, roomId);
    expect((await unpair(waiting, roomId, waiting.id)).status).toBe(204);
    expect((await listDevices(waiting, roomId)).status).toBe(401);
  });

  it("a waiting device expires after 10 minutes; the alarm deletes it and tells the baby", async () => {
    const { roomId, baby } = await setupRoom(0);
    const waiting = await newDevice();
    await joinWaiting(baby, waiting, roomId);
    const { sock } = await connect(baby, roomId);
    const stub = roomStub(roomId);
    const alarm = await runInDurableObject(stub, (_i: Room, s) => {
      s.storage.sql.exec("UPDATE pending SET expiresAt = ?", Date.now() - 1);
      return s.storage.getAlarm();
    });
    expect(alarm).not.toBeNull();
    expect(alarm!).toBeLessThanOrEqual(Date.now() + 10 * 60_000);
    expect(await runDurableObjectAlarm(stub)).toBe(true);
    expect(
      (await sock.nextOfType<{ devices: unknown[] }>("pending")).devices,
    ).toEqual([]);
    const rows = await runInDurableObject(stub, (_i: Room, s) =>
      s.storage.sql.exec("SELECT id FROM pending").toArray(),
    );
    expect(rows).toEqual([]);
    expect((await approve(baby, roomId, waiting)).status).toBe(404);
    sock.close();
  });
});

describe("GET /v1/rooms/:roomId/devices", () => {
  it("lists the devices for a paired device without connecting it", async () => {
    const { roomId, baby, parents } = await setupRoom(1);
    const { sock } = await connect(baby, roomId);
    const res = await listDevices(parents[0]!, roomId);
    expect(res.status).toBe(200);
    const body = (await json(res)) as {
      devices: unknown[];
      serverTime: number;
    };
    expect(body.serverTime).toEqual(expect.any(Number));
    expect(body.devices).toEqual([
      {
        id: baby.id,
        role: "baby",
        name: "Nursery",
        pairedAt: expect.any(Number),
        online: true,
        listening: true,
      },
      {
        id: parents[0]!.id,
        role: "parent",
        name: "Parent 1",
        pairedAt: expect.any(Number),
        online: false,
        listening: false,
        lastSeen: expect.any(Number),
        stopped: false,
      },
    ]);
    // Looking is invisible to the others: no presence.
    await sock.expectNone((m) => typeof m === "object" && m.t === "presence");
    sock.close();
  });

  it("strangers, bad signatures and unknown rooms all get the same answer", async () => {
    const { roomId, parents } = await setupRoom(1);
    const p = parents[0]!;
    const ts = Date.now();
    const nonce = randomB64u(16);
    const answers = [
      await listDevices(await newDevice(), roomId),
      await listDevices(p, randomB64u(16)),
      await api(`/v1/rooms/${roomId}/devices`, {
        headers: {
          "x-bm-device": p.id,
          "x-bm-ts": String(ts),
          "x-bm-nonce": nonce,
          "x-bm-sig": await sign(p, "nope"),
        },
      }),
    ];
    for (const res of answers) {
      expect(res.status).toBe(401);
      expect(await json(res)).toEqual({
        error: "unpaired",
        message: "unknown room or device, or bad signature",
      });
    }
    expect((await listDevices(p, roomId, ts - 10 * 60_000)).status).toBe(401);
  });

  it("refuses a replayed request", async () => {
    const { roomId, parents } = await setupRoom(1);
    const ts = Date.now();
    const nonce = randomB64u(16);
    expect((await listDevices(parents[0]!, roomId, ts, nonce)).status).toBe(
      200,
    );
    const again = await listDevices(parents[0]!, roomId, ts, nonce);
    expect(again.status).toBe(401);
    expect(await json(again)).toMatchObject({
      error: "unauthorized",
      message: "nonce already used",
    });
  });
});

describe("DELETE /v1/rooms/:roomId/devices/:deviceId", () => {
  it("a parent may remove itself; afterwards it is unknown", async () => {
    const { roomId, parents } = await setupRoom(2);
    const res = await unpair(parents[0]!, roomId, parents[0]!.id);
    expect(res.status).toBe(204);
    expect(await res.text()).toBe("");
    const again = await unpair(parents[0]!, roomId, parents[0]!.id);
    expect(again.status).toBe(401);
    expect(await json(again)).toMatchObject({ error: "unpaired" });
  });

  it("the baby may remove any parent; a parent may not remove another", async () => {
    const { roomId, baby, parents } = await setupRoom(2);
    const [a, b] = parents as [typeof baby, typeof baby];
    expect((await unpair(a, roomId, b.id)).status).toBe(403);
    expect((await unpair(a, roomId, baby.id)).status).toBe(403);
    expect((await unpair(baby, roomId, b.id)).status).toBe(204);
    expect((await unpair(baby, roomId, b.id)).status).toBe(404);
  });

  it("removing the baby deletes the whole room", async () => {
    const { roomId, baby, parents } = await setupRoom(1);
    const { sock } = await connect(parents[0]!, roomId);
    expect((await unpair(baby, roomId, baby.id)).status).toBe(204);
    expect(await sock.waitClosed()).toBe(4003);
    expect((await listDevices(parents[0]!, roomId)).status).toBe(401);
    const state = await runInDurableObject(roomStub(roomId), async (_i, s) => ({
      tables: s.storage.sql
        .exec(
          "SELECT name FROM sqlite_master WHERE type = 'table' AND name NOT LIKE '_cf%'",
        )
        .toArray(),
      alarm: await s.storage.getAlarm(),
    }));
    expect(state).toEqual({ tables: [], alarm: null });
    // The id can be used for a new room afterwards.
    expect((await createRoom(await newDevice(), roomId)).res.status).toBe(201);
  });

  it("closes the removed device's sockets with 4003 and tells the others", async () => {
    const { roomId, baby, parents } = await setupRoom(2);
    const [a, b] = parents as [typeof baby, typeof baby];
    const sb = (await connect(baby, roomId)).sock;
    const sa = (await connect(a, roomId)).sock;
    const sbb = (await connect(b, roomId)).sock;
    await sb.nextOfType("presence");
    await sb.nextOfType("presence");
    expect((await unpair(baby, roomId, a.id)).status).toBe(204);
    expect(await sa.waitClosed()).toBe(4003);
    const devices = await sb.nextOfType<{ devices: { id: string }[] }>(
      "devices",
    );
    expect(devices.devices.map((d) => d.id)).toEqual([baby.id, b.id]);
    await sbb.nextOfType("devices");
    await sb.expectNone(
      (m) => typeof m === "object" && m.t === "presence" && m.id === a.id,
    );
    sb.close();
    sbb.close();
  });

  it("validates auth headers and checks signature, skew and nonce", async () => {
    const { roomId, baby, parents } = await setupRoom(1);
    const p = parents[0]!;
    expect(
      (await api(`/v1/rooms/${roomId}/devices/${p.id}`, { method: "DELETE" }))
        .status,
    ).toBe(400);
    expect((await unpair(baby, randomB64u(16), p.id)).status).toBe(401);
    expect((await unpair(await newDevice(), roomId, p.id)).status).toBe(401);
    expect(
      (await unpair(baby, roomId, p.id, Date.now() - 6 * 60_000)).status,
    ).toBe(401);
    const res = await api(`/v1/rooms/${roomId}/devices/${p.id}`, {
      method: "DELETE",
      headers: {
        "x-bm-device": baby.id,
        "x-bm-ts": String(Date.now()),
        "x-bm-nonce": randomB64u(16),
        "x-bm-sig": await sign(baby, "x"),
      },
    });
    expect(res.status).toBe(401);
    expect(
      (await api(`/v1/rooms/${roomId}/devices/bad`, { method: "DELETE" }))
        .status,
    ).toBe(400);
  });
});
