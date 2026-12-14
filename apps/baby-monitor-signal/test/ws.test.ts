import {
  evictDurableObject,
  runDurableObjectAlarm,
  runInDurableObject,
} from "cloudflare:test";
import type { Room } from "../src/room";
import { describe, expect, it } from "vitest";
import {
  api,
  connect,
  listDevices,
  newDevice,
  randomB64u,
  roomStub,
  setupRoom,
  sealed,
  sign,
  TestSocket,
  unpair,
  wsUpgrade,
  wsUrl,
  json,
} from "./helpers";

type Msg = Record<string, unknown>;
const isType = (t: string) => (m: Msg | string) =>
  typeof m === "object" && m.t === t;

describe("WebSocket auth (before the upgrade)", () => {
  it("connects and sends welcome with devices, role and ICE servers", async () => {
    const { roomId, baby, parents } = await setupRoom(1);
    const before = Date.now();
    const { sock, welcome } = await connect(baby, roomId);
    expect(welcome).toEqual({
      t: "welcome",
      you: baby.id,
      role: "baby",
      devices: [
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
      ],
      pending: [],
      iceServers: [{ urls: ["stun:stun.cloudflare.com:3478"] }],
      serverTime: expect.any(Number),
    });
    expect(welcome.serverTime as number).toBeGreaterThanOrEqual(before);
    sock.close();
  });

  it("one answer for an unknown room, an unknown device and a bad signature", async () => {
    const { roomId, baby } = await setupRoom(0);
    const stranger = await newDevice();
    const answers = [
      await wsUpgrade(await wsUrl(baby, randomB64u(16))),
      await wsUpgrade(await wsUrl(stranger, roomId)),
      await wsUpgrade(
        await wsUrl(baby, roomId, { sig: await sign(baby, "nope") }),
      ),
      // Signed by another key for the baby's id.
      await wsUpgrade(await wsUrl(stranger, roomId, { deviceId: baby.id })),
    ];
    for (const res of answers) {
      expect(res.status).toBe(401);
      expect(await json(res)).toMatchObject({ error: "unpaired" });
    }
  });

  it("401 on clock skew", async () => {
    const { roomId, baby } = await setupRoom(0);
    const res = await wsUpgrade(
      await wsUrl(baby, roomId, { ts: Date.now() - 5 * 60_000 - 1000 }),
    );
    expect(res.status).toBe(401);
    expect(typeof (await json(res)).serverTime).toBe("number");
    expect(
      (
        await wsUpgrade(
          await wsUrl(baby, roomId, { ts: Date.now() + 6 * 60_000 }),
        )
      ).status,
    ).toBe(401);
  });

  it("401 on nonce replay", async () => {
    const { roomId, baby } = await setupRoom(0);
    const path = await wsUrl(baby, roomId);
    const first = await wsUpgrade(path);
    expect(first.status).toBe(101);
    const sock = new TestSocket(first.webSocket!);
    const replay = await wsUpgrade(path);
    expect(replay.status).toBe(401);
    expect(await json(replay)).toMatchObject({ error: "unauthorized" });
    sock.close();
  });

  it("400 for missing or malformed query parameters and non-upgrade requests", async () => {
    const { roomId, baby } = await setupRoom(0);
    const good = new URL("https://x" + (await wsUrl(baby, roomId)));
    for (const key of ["device", "ts", "nonce", "sig"]) {
      const q = new URLSearchParams(good.search);
      q.delete(key);
      expect((await wsUpgrade(`${good.pathname}?${q}`)).status, key).toBe(400);
    }
    const q = new URLSearchParams(good.search);
    q.set("nonce", randomB64u(8));
    expect((await wsUpgrade(`${good.pathname}?${q}`)).status).toBe(400);
    expect((await api(good.pathname + good.search)).status).toBe(400);
    // That plain GET didn't use up the nonce.
    const sock = new TestSocket(
      (await wsUpgrade(good.pathname + good.search)).webSocket!,
    );
    sock.close();
  });
});

describe("relay", () => {
  it("passes the sealed box, the type and the addressing; nothing else", async () => {
    const { roomId, baby, parents } = await setupRoom(2);
    const sb = (await connect(baby, roomId)).sock;
    const sp = (await connect(parents[0]!, roomId)).sock;
    const sq = (await connect(parents[1]!, roomId)).sock;
    sp.send({
      ...sealed("offer", baby.id),
      sdp: "v=0...",
      extra: { nested: [1, 2] },
    });
    expect(await sb.nextOfType("offer")).toEqual({
      t: "offer",
      from: parents[0]!.id,
      to: baby.id,
      box: "c2VhbGVk",
    });
    await sq.expectNone(isType("offer"));
    sb.close();
    sp.close();
    sq.close();
  });

  it("drops relayed types without a sealed box", async () => {
    const { roomId, baby, parents } = await setupRoom(1);
    const sb = (await connect(baby, roomId)).sock;
    const sp = (await connect(parents[0]!, roomId)).sock;
    sp.send({ t: "cmd", to: baby.id, name: "stop_session", on: true });
    sp.send({ t: "settings", to: baby.id, box: 1 });
    sp.send(sealed("cmd", baby.id));
    expect(await sb.nextOfType("cmd")).toMatchObject({ box: "c2VhbGVk" });
    await sb.expectNone(isType("settings"));
    sb.close();
    sp.close();
  });

  it("delivers a message to the one device it is addressed to, and drops one without 'to'", async () => {
    const { roomId, baby, parents } = await setupRoom(2);
    const sb = (await connect(baby, roomId)).sock;
    const sp = (await connect(parents[0]!, roomId)).sock;
    const sq = (await connect(parents[1]!, roomId)).sock;
    sb.send({ t: "status", box: "c2VhbGVk" });
    sb.send(sealed("answer", parents[1]!.id));
    expect(await sq.nextOfType("answer")).toEqual({
      ...sealed("answer", parents[1]!.id),
      from: baby.id,
    });
    await sp.expectNone(isType("answer"));
    sp.send({ t: "offer", box: "c2VhbGVk" });
    sp.send(sealed("bye", baby.id));
    await sb.nextOfType("bye");
    expect((sb.messages as Msg[]).filter(isType("offer"))).toEqual([]);
    await sp.expectNone(isType("status"));
    await sq.expectNone(isType("status"));
    sb.close();
    sp.close();
    sq.close();
  });

  it("overwrites a spoofed from", async () => {
    const { roomId, baby, parents } = await setupRoom(1);
    const sb = (await connect(baby, roomId)).sock;
    const sp = (await connect(parents[0]!, roomId)).sock;
    sp.send(sealed("cmd", baby.id, { from: baby.id }));
    expect(await sb.nextOfType("cmd")).toEqual({
      ...sealed("cmd", baby.id),
      from: parents[0]!.id,
    });
    sb.close();
    sp.close();
  });

  it("relays every allowed type in its direction", async () => {
    const { roomId, baby, parents } = await setupRoom(1);
    const sb = (await connect(baby, roomId)).sock;
    const sp = (await connect(parents[0]!, roomId)).sock;
    for (const t of [
      "hello",
      "offer",
      "ice",
      "hangup",
      "cmd",
      "settings",
      "bye",
    ]) {
      sp.send(sealed(t, baby.id));
      expect(await sb.nextOfType(t)).toMatchObject({ t, from: parents[0]!.id });
    }
    for (const t of [
      "hello",
      "answer",
      "ice",
      "hangup",
      "status",
      "alert",
      "alert_end",
      "bye",
    ]) {
      sb.send(sealed(t, parents[0]!.id));
      expect(await sp.nextOfType(t)).toMatchObject({ t, from: baby.id });
    }
    sb.close();
    sp.close();
  });

  it("drops unknown types, inherited property names, wrong directions, non-JSON, non-objects and binary frames", async () => {
    const { roomId, baby, parents } = await setupRoom(1);
    const sb = (await connect(baby, roomId)).sock;
    const sp = (await connect(parents[0]!, roomId)).sock;
    await sb.nextOfType("presence");
    sp.send(sealed("welcome", baby.id));
    sp.send(sealed("presence", baby.id, { id: "x", online: true }));
    sp.send(sealed("pending", baby.id));
    sp.send(sealed("status", baby.id)); // baby→parents only
    sp.send(sealed("alert", baby.id));
    sp.send(sealed("nope", baby.id));
    for (const t of ["__proto__", "constructor", "toString", "hasOwnProperty"])
      sp.send(sealed(t, baby.id));
    sp.send(`{"t":"__proto__","to":"${baby.id}","box":"x"}`);
    sp.send({ to: baby.id, box: "x" });
    sp.send("not json");
    sp.send("[1,2]");
    sp.send("null");
    sp.ws.send(new Uint8Array([1, 2, 3]));
    sb.send(sealed("offer", parents[0]!.id)); // parent→baby only
    sb.send(sealed("cmd", parents[0]!.id));
    sb.send(sealed("settings", parents[0]!.id));
    await sb.expectNone(isType("presence"));
    sp.send(sealed("bye", baby.id)); // a marker that does get through
    await sb.nextOfType("bye");
    expect(sb.messages).toEqual([]);
    await sp.expectNone();
    sb.close();
    sp.close();
  });

  it("parents cannot address other parents", async () => {
    const { roomId, baby, parents } = await setupRoom(2);
    const sb = (await connect(baby, roomId)).sock;
    const sp = (await connect(parents[0]!, roomId)).sock;
    const sq = (await connect(parents[1]!, roomId)).sock;
    sp.send(sealed("ice", parents[1]!.id));
    await sq.expectNone(isType("ice"));
    await sb.expectNone(isType("ice"));
    sb.close();
    sp.close();
    sq.close();
  });

  it("drops a message for an offline or unknown device, or for the sender itself, without a word", async () => {
    const { roomId, baby, parents } = await setupRoom(2);
    const sp = (await connect(parents[0]!, roomId)).sock;
    sp.send(sealed("offer", baby.id)); // baby offline
    sp.send(sealed("offer", randomB64u(16)));
    sp.send(sealed("offer", parents[0]!.id));
    const sb = (await connect(baby, roomId)).sock;
    sb.send(sealed("answer", parents[1]!.id)); // that parent is offline
    sb.send(sealed("status", parents[0]!.id));
    await sp.nextOfType("status");
    const notPresence = (m: Msg | string) =>
      typeof m === "object" && m.t !== "presence";
    expect((sp.messages as Msg[]).filter(notPresence)).toEqual([]);
    await sb.expectNone(notPresence);
    sb.close();
    sp.close();
  });

  it("closes a socket that goes beyond the relay budget instead of dropping its messages in silence", async () => {
    const { roomId, baby, parents } = await setupRoom(1);
    const sb = (await connect(baby, roomId)).sock;
    const sp = (await connect(parents[0]!, roomId)).sock;
    await sb.nextOfType("presence");
    for (let i = 0; i < 500; i++)
      sp.send(sealed("ice", baby.id, { box: `b${i}` }));
    expect(await sp.waitClosed()).toBe(4004);
    const ices = sb.messages.filter(
      (m) => typeof m === "object" && (m as Msg).t === "ice",
    );
    // Everything up to the budget went through; nothing after it was swallowed on an open socket.
    expect(ices.length).toBeGreaterThanOrEqual(400);
    expect(ices.length).toBeLessThan(500);
    // The others hear it is gone, and it can connect again at once.
    expect(await sb.nextOfType("presence")).toMatchObject({
      id: parents[0]!.id,
      online: false,
    });
    const again = (await connect(parents[0]!, roomId)).sock;
    again.send(sealed("settings", baby.id));
    await sb.nextOfType("settings");
    again.close();
    sb.close();
  });

  it("never limits alerts, their end, goodbyes or leave", async () => {
    const { roomId, baby, parents } = await setupRoom(1);
    const sb = (await connect(baby, roomId)).sock;
    const sp = (await connect(parents[0]!, roomId)).sock;
    await sb.nextOfType("presence");
    for (let i = 0; i < 395; i++) sb.send(sealed("status", parents[0]!.id));
    // The budget is spent on statuses: the safety messages still go through, and the socket stays open for them.
    for (const t of ["alert", "alert_end", "bye"])
      for (let i = 0; i < 50; i++)
        sb.send(sealed(t, parents[0]!.id, { box: `${t}${i}` }));
    sb.send({ t: "leave" });
    const count = (t: string) =>
      sp.messages.filter((m) => typeof m === "object" && (m as Msg).t === t)
        .length;
    await sp.next(
      (m) => typeof m === "object" && m.t === "bye" && m.box === "bye49",
    );
    expect(count("alert")).toBe(50);
    expect(count("alert_end")).toBe(50);
    expect(count("bye")).toBe(49); // and the last one, taken by next()
    expect(sb.closeCode).toBeNull();
    sb.close();
    sp.close();
  });

  it("closes with 1009 for frames over 64 KiB, accepts exactly 64 KiB", async () => {
    const { roomId, baby, parents } = await setupRoom(1);
    const sb = (await connect(baby, roomId)).sock;
    const sp = (await connect(parents[0]!, roomId)).sock;
    const head = JSON.stringify({ t: "ice", to: baby.id, box: "" });
    const fit = JSON.stringify({
      t: "ice",
      to: baby.id,
      box: "x".repeat(65536 - head.length),
    });
    expect(new TextEncoder().encode(fit).length).toBe(65536);
    sp.send(fit);
    expect(await sb.nextOfType("ice")).toMatchObject({ from: parents[0]!.id });
    sp.send(fit.replace('"t"', '"t" ')); // 65537 bytes
    expect(await sp.waitClosed()).toBe(1009);
    // Multi-byte characters are counted as UTF-8 bytes.
    const sp2 = (await connect(parents[0]!, roomId)).sock;
    sp2.send(
      JSON.stringify({ t: "ice", to: baby.id, box: "€".repeat(22_000) }),
    );
    expect(await sp2.waitClosed()).toBe(1009);
    sb.close();
  });

  it("answers ping with pong (auto-response)", async () => {
    const { roomId, baby } = await setupRoom(0);
    const sb = (await connect(baby, roomId)).sock;
    sb.send("ping");
    expect(await sb.next((m) => m === "pong")).toBe("pong");
    sb.close();
  });

  it("keeps relaying after the Durable Object hibernates", async () => {
    const { roomId, baby, parents } = await setupRoom(1);
    const sb = (await connect(baby, roomId)).sock;
    const sp = (await connect(parents[0]!, roomId)).sock;
    await sb.nextOfType("presence");
    await evictDurableObject(roomStub(roomId));
    sb.send("ping");
    expect(await sb.next((m) => m === "pong")).toBe("pong");
    sp.send(sealed("cmd", baby.id));
    expect(await sb.nextOfType("cmd")).toMatchObject({ from: parents[0]!.id });
    sb.send(sealed("alert", parents[0]!.id));
    expect(await sp.nextOfType("alert")).toMatchObject({ from: baby.id });
    sp.close();
    expect(await sb.nextOfType("presence")).toEqual({
      t: "presence",
      id: parents[0]!.id,
      online: false,
      listening: false,
    });
    sb.close();
  });
});

describe("presence and devices", () => {
  it("broadcasts presence when another device connects and disconnects", async () => {
    const { roomId, baby, parents } = await setupRoom(1);
    const sb = (await connect(baby, roomId)).sock;
    const { sock: sp, welcome } = await connect(parents[0]!, roomId);
    expect(
      (welcome.devices as Msg[]).find((d) => d.id === baby.id)?.online,
    ).toBe(true);
    expect(await sb.nextOfType("presence")).toEqual({
      t: "presence",
      id: parents[0]!.id,
      online: true,
      listening: true,
    });
    await sp.expectNone(isType("presence")); // no presence about yourself
    sp.close();
    expect(await sb.nextOfType("presence")).toEqual({
      t: "presence",
      id: parents[0]!.id,
      online: false,
      listening: false,
    });
    sb.close();
  });

  it("says when an offline device was last connected, and whether it said goodbye first", async () => {
    const { roomId, baby, parents } = await setupRoom(2);
    // A parent stays connected to see the baby come and go; the other one looks at the welcome.
    const watcher = (await connect(parents[1]!, roomId)).sock;
    const peek = async () => {
      const { sock, welcome } = await connect(parents[0]!, roomId);
      sock.close();
      return (welcome.devices as Msg[]).find((d) => d.id === baby.id)!;
    };
    const babyGone = () =>
      watcher.next(
        (m) =>
          typeof m === "object" &&
          m.t === "presence" &&
          m.id === baby.id &&
          m.online === false,
      );

    // Closed without a word (the app was killed, or the pairing screen closed): off, cause unknown.
    let sb = (await connect(baby, roomId)).sock;
    const closedAt = Date.now();
    sb.close();
    await babyGone();
    const off = await peek();
    expect(off).toMatchObject({ online: false, stopped: false });
    expect(off.lastSeen as number).toBeGreaterThanOrEqual(closedAt - 1000);

    // Listening: neither field.
    sb = (await connect(baby, roomId)).sock;
    expect(await peek()).toEqual({
      id: baby.id,
      role: "baby",
      name: "Nursery",
      pairedAt: expect.any(Number),
      online: true,
      listening: true,
    });

    // Stopped on purpose: it says it is leaving, then closes. (Not relayed: it is for the server.)
    sb.send({ t: "leave" });
    await watcher.expectNone(isType("leave"));
    sb.close();
    await babyGone();
    expect(await peek()).toMatchObject({ online: false, stopped: true });

    // A new connection clears it at once, even before it closes.
    sb = (await connect(baby, roomId)).sock;
    const back = await peek();
    expect(back.online).toBe(true);
    expect(back.stopped).toBeUndefined();
    sb.send({ t: "leave" });
    sb.close();
    await babyGone();
    sb = (await connect(baby, roomId)).sock;
    sb.close();
    await babyGone();
    expect(await peek()).toMatchObject({ online: false, stopped: false });
    watcher.close();
  });

  it("a newer socket of the same device replaces the old one with 4001, without presence churn", async () => {
    const { roomId, baby, parents } = await setupRoom(1);
    const sb = (await connect(baby, roomId)).sock;
    const first = (await connect(parents[0]!, roomId)).sock;
    await sb.nextOfType("presence");
    const second = (await connect(parents[0]!, roomId)).sock;
    expect(await first.waitClosed()).toBe(4001);
    await sb.expectNone(isType("presence"), 200);
    second.send(sealed("bye", baby.id));
    expect(await sb.nextOfType("bye")).toMatchObject({ from: parents[0]!.id });
    second.close();
    expect(await sb.nextOfType("presence")).toMatchObject({ online: false });
    sb.close();
  });

  it("an upgrade signed before the live socket arrives late and is refused: it never replaces it", async () => {
    const { roomId, baby, parents } = await setupRoom(1);
    const watcher = (await connect(parents[0]!, roomId)).sock;
    // The phone's first attempt is held up on the way; it gives up and connects again, and that socket is up.
    const lateTs = Date.now() - 31_000;
    const current = (await connect(baby, roomId)).sock;
    await watcher.nextOfType("presence");
    const late = await wsUpgrade(await wsUrl(baby, roomId, { ts: lateTs }));
    expect(late.status).toBe(409);
    expect(await json(late)).toMatchObject({ error: "superseded" });
    await current.expectNone(() => false, 200);
    expect(current.closeCode).toBeNull();
    await watcher.expectNone(isType("presence"), 200);
    // The live socket still relays.
    current.send(sealed("status", parents[0]!.id));
    expect(await watcher.nextOfType("status")).toMatchObject({ from: baby.id });
    // A newer one still replaces it, as before.
    const next = (await connect(baby, roomId)).sock;
    expect(await current.waitClosed()).toBe(4001);
    next.close();
    watcher.close();
  });

  it("a socket outside a session can't end the device's running session, until it said it is leaving", async () => {
    const { roomId, baby, parents } = await setupRoom(1);
    const session = (await connect(parents[0]!, roomId)).sock;
    // A one-off stop (or a pairing screen) that connects while the session runs: refused, the session stays.
    const stop = await wsUpgrade(
      await wsUrl(parents[0]!, roomId, { listening: false }),
    );
    expect(stop.status).toBe(409);
    expect(await json(stop)).toMatchObject({ error: "superseded" });
    expect(session.closeCode).toBeNull();
    const list = (await json(await listDevices(baby, roomId))).devices as Msg[];
    expect(list.find((d) => d.id === parents[0]!.id)).toMatchObject({
      online: true,
      listening: true,
    });
    // Once the session said `leave`, it may.
    session.send({ t: "leave" });
    const after = (await connect(parents[0]!, roomId, { listening: false }))
      .sock;
    expect(await session.waitClosed()).toBe(4001);
    after.close();
    // And a session's socket always replaces one outside a session.
    const pairing = (await connect(baby, roomId, { listening: false })).sock;
    const babySession = (await connect(baby, roomId)).sock;
    expect(await pairing.waitClosed()).toBe(4001);
    babySession.close();
  });

  it("a socket of a removed device is closed with 4003 and cannot relay", async () => {
    const { roomId, baby, parents } = await setupRoom(1);
    const sb = (await connect(baby, roomId)).sock;
    const sp = (await connect(parents[0]!, roomId)).sock;
    expect((await unpair(parents[0]!, roomId, parents[0]!.id)).status).toBe(
      204,
    );
    expect(await sp.waitClosed()).toBe(4003);
    expect(await sb.nextOfType("devices")).toEqual({
      t: "devices",
      devices: [
        {
          id: baby.id,
          role: "baby",
          name: "Nursery",
          pairedAt: expect.any(Number),
          online: true,
          listening: true,
        },
      ],
    });
    // It can no longer connect either.
    expect((await wsUpgrade(await wsUrl(parents[0]!, roomId))).status).toBe(
      401,
    );
    sb.close();
  });

  it("a socket that only waits (pairing, a one-off stop) is online but not listening", async () => {
    const { roomId, baby, parents } = await setupRoom(1);
    const watcher = (await connect(parents[0]!, roomId)).sock;
    const babyNow = async () =>
      (
        (await json(await listDevices(parents[0]!, roomId))).devices as Msg[]
      ).find((d) => d.id === baby.id)!;
    const presence = () => watcher.nextOfType("presence");

    // The pairing screen: connected, not listening, and nothing about a session that never ran.
    const pairing = (await connect(baby, roomId, { listening: false })).sock;
    expect(await presence()).toEqual({
      t: "presence",
      id: baby.id,
      online: true,
      listening: false,
    });
    expect(await babyNow()).toMatchObject({
      online: true,
      listening: false,
      stopped: false,
    });

    // Its session starts: the session's socket replaces the pairing one, and only now does it listen.
    const session = (await connect(baby, roomId)).sock;
    expect(await pairing.waitClosed()).toBe(4001);
    expect(await presence()).toEqual({
      t: "presence",
      id: baby.id,
      online: true,
      listening: true,
    });
    expect(await babyNow()).toMatchObject({ online: true, listening: true });

    // Stopped on purpose, then back on the pairing screen: stopped since then, though connected.
    session.send({ t: "leave" });
    const stoppedAt = Date.now();
    const again = (await connect(baby, roomId, { listening: false })).sock;
    expect(await session.waitClosed()).toBe(4001);
    expect(await presence()).toMatchObject({ online: true, listening: false });
    const stopped = await babyNow();
    expect(stopped).toMatchObject({
      online: true,
      listening: false,
      stopped: true,
    });
    expect(stopped.lastSeen as number).toBeGreaterThanOrEqual(stoppedAt - 1000);

    // Leaving the pairing screen changes nothing about when the session ended.
    again.close();
    expect(await presence()).toMatchObject({ online: false, listening: false });
    expect(await babyNow()).toMatchObject({
      online: false,
      stopped: true,
      lastSeen: stopped.lastSeen,
    });
    watcher.close();
  });

  it("a session's socket replaced by the same device's next session: no false stop, and the new session is announced", async () => {
    const { roomId, baby, parents } = await setupRoom(1);
    const watcher = (await connect(parents[0]!, roomId)).sock;
    const first = (await connect(baby, roomId)).sock;
    await watcher.nextOfType("presence");
    // A reconnect (no `leave`): nothing to say.
    const again = (await connect(baby, roomId)).sock;
    expect(await first.waitClosed()).toBe(4001);
    await watcher.expectNone(isType("presence"), 200);
    // Stop and Start in quick succession: the old socket said `leave` (its goodbye reached the parents), the new
    // session connects before it closed. The parents hear of the new session, and nobody sees it stopped.
    again.send({ t: "leave" });
    const second = (await connect(baby, roomId)).sock;
    expect(await again.waitClosed()).toBe(4001);
    expect(await watcher.nextOfType("presence")).toEqual({
      t: "presence",
      id: baby.id,
      online: true,
      listening: true,
    });
    await watcher.expectNone(isType("presence"), 200);
    const devices = (await json(await listDevices(parents[0]!, roomId)))
      .devices as Msg[];
    expect(devices.find((d) => d.id === baby.id)).toMatchObject({
      online: true,
      listening: true,
    });
    second.close();
    expect(await watcher.nextOfType("presence")).toMatchObject({
      online: false,
    });
    const after = (await json(await listDevices(parents[0]!, roomId)))
      .devices as Msg[];
    expect(after.find((d) => d.id === baby.id)).toMatchObject({
      stopped: false,
    });
    watcher.close();
  });
});

describe("liveness", () => {
  const setLiveness = (roomId: string, ms: number) =>
    runInDurableObject(roomStub(roomId), (room: Room) => {
      room.livenessMs = ms;
      room.sweepIntervalMs = ms / 3;
    });
  const wait = (ms: number) => new Promise((r) => setTimeout(r, ms));

  it("a socket that stops pinging is gone: offline at once to a look, closed with 4002, and the others hear it", async () => {
    const { roomId, baby, parents } = await setupRoom(1);
    const watcher = (await connect(parents[0]!, roomId)).sock;
    const connectedAt = Date.now();
    const sb = (await connect(baby, roomId)).sock;
    await watcher.nextOfType("presence");
    await setLiveness(roomId, 300);
    // The parent keeps pinging; the baby phone has died (no ping, and TCP hasn't noticed).
    for (let i = 0; i < 6; i++) {
      watcher.send("ping");
      await wait(100);
    }
    const res = await listDevices(parents[0]!, roomId);
    const babyNow = ((await json(res)).devices as Msg[]).find(
      (d) => d.id === baby.id,
    )!;
    expect(babyNow).toMatchObject({
      online: false,
      listening: false,
      stopped: false,
    });
    // Off since it was last heard of, not since the server noticed.
    expect(babyNow.lastSeen as number).toBeLessThan(connectedAt + 300);
    expect(await watcher.nextOfType("presence")).toEqual({
      t: "presence",
      id: baby.id,
      online: false,
      listening: false,
    });
    expect(await sb.waitClosed()).toBe(4002);
    // The pinging parent is still there.
    const parentNow = (
      (await json(await listDevices(baby, roomId))).devices as Msg[]
    ).find((d) => d.id === parents[0]!.id)!;
    expect(parentNow).toMatchObject({ online: true, listening: true });
    watcher.close();
  });

  it("a message that wakes the room also finds the silent sockets", async () => {
    const { roomId, baby, parents } = await setupRoom(2);
    const sb = (await connect(baby, roomId)).sock;
    const dead = (await connect(parents[1]!, roomId)).sock;
    const sp = (await connect(parents[0]!, roomId)).sock;
    await setLiveness(roomId, 300);
    for (let i = 0; i < 6; i++) {
      sb.send("ping");
      sp.send("ping");
      await wait(100);
    }
    sb.send(sealed("status", parents[0]!.id));
    expect(await sp.nextOfType("status")).toMatchObject({ from: baby.id });
    expect(
      await sb.next(
        (m) =>
          typeof m === "object" &&
          m.t === "presence" &&
          m.id === parents[1]!.id &&
          m.online === false,
      ),
    ).toBeTruthy();
    expect(await dead.waitClosed()).toBe(4002);
    sb.close();
    sp.close();
  });

  it("a stale socket replaced by a new one of the same device: one presence, as it is back", async () => {
    const { roomId, baby, parents } = await setupRoom(1);
    const watcher = (await connect(parents[0]!, roomId)).sock;
    const old = (await connect(baby, roomId)).sock;
    await watcher.nextOfType("presence");
    await setLiveness(roomId, 300);
    for (let i = 0; i < 5; i++) {
      watcher.send("ping");
      await wait(100);
    }
    // The phone reconnects on a new network; its old socket never pinged again.
    const fresh = (await connect(baby, roomId)).sock;
    expect(await old.waitClosed()).toBe(4002);
    const seen = [
      await watcher.nextOfType("presence"),
      await watcher.nextOfType("presence"),
    ];
    expect(seen).toEqual([
      { t: "presence", id: baby.id, online: false, listening: false },
      { t: "presence", id: baby.id, online: true, listening: true },
    ]);
    fresh.close();
    watcher.close();
  });

  it("open sockets arm at most a one-shot startup check, never a periodic liveness alarm", async () => {
    const { roomId, baby, parents } = await setupRoom(1);
    const sb = (await connect(baby, roomId)).sock;
    const nextAlarm = () =>
      runInDurableObject(roomStub(roomId), (room: Room) =>
        (room as unknown as { nextAlarm(): number }).nextAlarm(),
      );
    const storedAlarm = () =>
      runInDurableObject(roomStub(roomId), (_r: Room, state) =>
        state.storage.getAlarm(),
      );
    // Baby alone: no liveness alarm armed.
    expect((await nextAlarm()) - Date.now()).toBeGreaterThan(60 * 60_000);
    expect((await storedAlarm())! - Date.now()).toBeGreaterThan(5 * 60_000);

    // Parent connects: arms one one-shot check for the existing baby socket, while nextAlarm stays at 90 days.
    const sp = (await connect(parents[0]!, roomId)).sock;
    await sb.nextOfType("presence");
    expect((await nextAlarm()) - Date.now()).toBeGreaterThan(60 * 60_000);
    expect((await storedAlarm())! - Date.now()).toBeLessThanOrEqual(45_100);

    // Once that alarm fires while both sockets are alive, it re-arms for 90 days (never periodic).
    expect(await runDurableObjectAlarm(roomStub(roomId))).toBe(true);
    expect((await storedAlarm())! - Date.now()).toBeGreaterThan(60 * 60_000);
    sb.close();
    sp.close();
  });

  it("the one-shot startup alarm sweeps a silently-dead baby when a parent connects without sending check", async () => {
    const { roomId, baby, parents } = await setupRoom(1);
    const sb = (await connect(baby, roomId)).sock;
    await setLiveness(roomId, 300);
    const sp = (await connect(parents[0]!, roomId)).sock;
    await sb.nextOfType("presence");
    for (let i = 0; i < 6; i++) {
      sp.send("ping");
      await wait(100);
    }
    expect(await runDurableObjectAlarm(roomStub(roomId))).toBe(true);
    expect(await sp.nextOfType("presence")).toMatchObject({
      id: baby.id,
      online: false,
      listening: false,
    });
    expect(await sb.waitClosed()).toBe(4002);
    const storedAlarm = await runInDurableObject(
      roomStub(roomId),
      (_r: Room, state) => state.storage.getAlarm(),
    );
    expect(storedAlarm! - Date.now()).toBeGreaterThan(60 * 60_000);
    sp.close();
  });

  it("an on-demand check sweeps stale sockets, records lastSeen at aliveAt, and is not relayed", async () => {
    const { roomId, baby, parents } = await setupRoom(1);
    const watcher = (await connect(parents[0]!, roomId)).sock;
    const sb = (await connect(baby, roomId)).sock;
    const connectedAt = Date.now();
    await watcher.nextOfType("presence");
    await setLiveness(roomId, 300);
    for (let i = 0; i < 6; i++) {
      watcher.send("ping");
      await wait(100);
    }
    watcher.send({ t: "check" });
    expect(await watcher.nextOfType("presence")).toEqual({
      t: "presence",
      id: baby.id,
      online: false,
      listening: false,
    });
    expect(await sb.waitClosed()).toBe(4002);
    await sb.expectNone(isType("check"), 50);
    const res = await listDevices(parents[0]!, roomId);
    const babyNow = ((await json(res)).devices as Msg[]).find(
      (d) => d.id === baby.id,
    )!;
    expect(babyNow).toMatchObject({
      online: false,
      listening: false,
      stopped: false,
    });
    expect(babyNow.lastSeen as number).toBeLessThanOrEqual(connectedAt);
    watcher.close();
  });

  it("check leaves live sockets open before livenessMs and rate-limits floods with 4004", async () => {
    const { roomId, baby, parents } = await setupRoom(1);
    const watcher = (await connect(parents[0]!, roomId)).sock;
    const sb = (await connect(baby, roomId)).sock;
    await watcher.nextOfType("presence");
    watcher.send({ t: "check" });
    await watcher.expectNone(isType("presence"), 100);
    for (let i = 0; i < 450; i++) watcher.send({ t: "check" });
    expect(await watcher.waitClosed()).toBe(4004);
    expect(await sb.nextOfType("presence")).toMatchObject({
      id: parents[0]!.id,
      online: false,
    });
    sb.close();
  });

  it("a late webSocketClose on an already-silent socket clamps lastSeen to aliveAt", async () => {
    const { roomId, baby, parents } = await setupRoom(1);
    const watcher = (await connect(parents[0]!, roomId)).sock;
    const sb = (await connect(baby, roomId)).sock;
    const connectedAt = Date.now();
    await watcher.nextOfType("presence");
    await setLiveness(roomId, 300);
    for (let i = 0; i < 6; i++) {
      watcher.send("ping");
      await wait(100);
    }
    // The baby socket went silent for > livenessMs before its TCP close finally arrives.
    sb.close();
    expect(await watcher.nextOfType("presence")).toEqual({
      t: "presence",
      id: baby.id,
      online: false,
      listening: false,
    });
    const res = await listDevices(parents[0]!, roomId);
    const babyNow = ((await json(res)).devices as Msg[]).find(
      (d) => d.id === baby.id,
    )!;
    expect(babyNow.lastSeen as number).toBeLessThanOrEqual(connectedAt);
    watcher.close();
  });
});
