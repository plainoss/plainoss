import { runDurableObjectAlarm, runInDurableObject } from "cloudflare:test";
import { describe, expect, it } from "vitest";
import type { Codes } from "../src/codes";
import {
  claimCode,
  codesStub,
  createRoom,
  invite,
  join,
  json,
  newDevice,
  newPairing,
  post,
  randomB64u,
  requestCode,
  roomStub,
  setupRoom,
  sign,
  unpair,
} from "./helpers";

// Each test uses its own client IP so the failure counters never interfere.
let ipCounter = 0;
const ip = () => `203.0.113.${++ipCounter}`;

describe("POST /v1/codes", () => {
  it("issues a 6-digit code that expires with the invite", async () => {
    const baby = await newDevice();
    const { roomId, pairing } = await createRoom(baby);
    const res = await requestCode(baby, roomId, pairing);
    expect(res.status).toBe(201);
    const body = await json<{ code: string; expiresAt: number }>(res);
    expect(body.code).toMatch(/^\d{6}$/);
    expect(body.expiresAt).toBeGreaterThan(Date.now() + 9 * 60_000);
    expect(body.expiresAt).toBeLessThanOrEqual(Date.now() + 10 * 60_000);
  });

  it("re-requesting for the same invite returns the same code", async () => {
    const baby = await newDevice();
    const { roomId, pairing } = await createRoom(baby);
    const a = await json<{ code: string }>(
      await requestCode(baby, roomId, pairing),
    );
    const b = await json<{ code: string }>(
      await requestCode(baby, roomId, pairing),
    );
    expect(b.code).toBe(a.code);
  });

  it("different invites get different codes", async () => {
    const { roomId, baby } = await setupRoom(0);
    const codes = new Set<string>();
    for (let i = 0; i < 3; i++) {
      const p = await newPairing();
      await invite(baby, roomId, p);
      codes.add(
        (await json<{ code: string }>(await requestCode(baby, roomId, p))).code,
      );
    }
    expect(codes.size).toBe(3);
  });

  it("404 when the secret matches no open invite, 410 when it expired", async () => {
    const baby = await newDevice();
    const { roomId, pairing } = await createRoom(baby);
    expect((await requestCode(baby, roomId, await newPairing())).status).toBe(
      404,
    );
    await runInDurableObject(roomStub(roomId), (_i, s) => {
      s.storage.sql.exec("UPDATE invites SET expiresAt = ?", Date.now() - 1);
    });
    expect((await requestCode(baby, roomId, pairing)).status).toBe(410);
  });

  it("only the baby, with a valid signature, may ask", async () => {
    const { roomId, baby, parents } = await setupRoom(1);
    const p = await newPairing();
    await invite(baby, roomId, p);
    expect((await requestCode(parents[0]!, roomId, p)).status).toBe(403);
    expect((await requestCode(await newDevice(), roomId, p)).status).toBe(401);
    expect((await requestCode(baby, randomB64u(16), p)).status).toBe(401);
    expect(
      (await requestCode(baby, roomId, p, Date.now() - 6 * 60_000)).status,
    ).toBe(401);
    const res = await post("/v1/codes", {
      roomId,
      deviceId: baby.id,
      secret: p.secret,
      ts: Date.now(),
      nonce: randomB64u(16),
      sig: await sign(baby, "x"),
    });
    expect(res.status).toBe(401);
    expect(
      (
        await post("/v1/codes", {
          roomId,
          deviceId: baby.id,
          secret: "short",
          ts: Date.now(),
          sig: "x",
        })
      ).status,
    ).toBe(400);
  });
});

describe("code lifetime", () => {
  const codeRows = (roomId: string) =>
    runInDurableObject(codesStub(), (_i: Codes, s) =>
      s.storage.sql
        .exec<{ code: string }>(
          "SELECT code FROM codes WHERE roomId = ?",
          roomId,
        )
        .toArray()
        .map((r) => r.code),
    );

  it("a room has at most 3 live codes", async () => {
    const { roomId, baby } = await setupRoom(0);
    const pairings: Awaited<ReturnType<typeof newPairing>>[] = [];
    for (let i = 0; i < 3; i++) {
      const p = await newPairing();
      pairings.push(p);
      await invite(baby, roomId, p);
      expect((await requestCode(baby, roomId, p)).status).toBe(201);
    }
    await runInDurableObject(roomStub(roomId), (_i, s) => {
      s.storage.sql.exec("DELETE FROM invites");
      for (const p of pairings)
        s.storage.sql.exec(
          "INSERT INTO invites (claimToken, expiresAt, createdAt) VALUES (?, ?, ?)",
          p.claimToken,
          Date.now() + 60_000,
          Date.now(),
        );
    });
    // A fourth live invite (inserted beside the trimming) gets no code.
    const extra = await newPairing();
    await runInDurableObject(roomStub(roomId), (_i, s) => {
      s.storage.sql.exec(
        "INSERT INTO invites (claimToken, expiresAt, createdAt) VALUES (?, ?, ?)",
        extra.claimToken,
        Date.now() + 60_000,
        Date.now(),
      );
    });
    const res = await requestCode(baby, roomId, extra);
    expect(res.status).toBe(409);
    expect(await codeRows(roomId)).toHaveLength(3);
  });

  it("a code goes when its invite is trimmed, used or the room is deleted", async () => {
    const { roomId, baby } = await setupRoom(0);
    const first = await newPairing();
    await invite(baby, roomId, first);
    await requestCode(baby, roomId, first);
    expect(await codeRows(roomId)).toHaveLength(1);
    // Three newer invites push the first one (and its code) out.
    for (let i = 0; i < 3; i++) {
      await new Promise((r) => setTimeout(r, 2));
      await invite(baby, roomId, await newPairing());
    }
    expect(await codeRows(roomId)).toHaveLength(0);

    const used = await newPairing();
    await invite(baby, roomId, used);
    await requestCode(baby, roomId, used);
    // Joining with the QR's secret directly (no claim) still retires the code.
    expect(
      (await join(await newDevice(), roomId, used.claimToken)).status,
    ).toBe(202);
    expect(await codeRows(roomId)).toHaveLength(0);

    const last = await newPairing();
    await invite(baby, roomId, last);
    await requestCode(baby, roomId, last);
    expect(await codeRows(roomId)).toHaveLength(1);
    expect((await unpair(baby, roomId, baby.id)).status).toBe(204);
    expect(await codeRows(roomId)).toHaveLength(0);
  });
});

describe("POST /v1/codes/claim", () => {
  it("returns roomId and secret once, and the parent can join with them", async () => {
    const baby = await newDevice();
    const { roomId, pairing } = await createRoom(baby);
    const { code } = await json<{ code: string }>(
      await requestCode(baby, roomId, pairing),
    );
    const from = ip();
    const res = await claimCode(code, from);
    expect(res.status).toBe(200);
    expect(await json(res)).toEqual({ roomId, secret: pairing.secret });
    const again = await claimCode(code, from);
    expect(again.status).toBe(404);
    expect(await json(again)).toMatchObject({ error: "not_found" });
    // The secret is gone from the Codes object.
    const rows = await runInDurableObject(codesStub(), (_i: Codes, s) =>
      s.storage.sql.exec("SELECT * FROM codes WHERE code = ?", code).toArray(),
    );
    expect(rows).toEqual([]);
    expect(
      (await join(await newDevice(), roomId, pairing.claimToken)).status,
    ).toBe(202);
  });

  it("expired codes are not claimable", async () => {
    const baby = await newDevice();
    const { roomId, pairing } = await createRoom(baby);
    const { code } = await json<{ code: string }>(
      await requestCode(baby, roomId, pairing),
    );
    await runInDurableObject(codesStub(), (_i: Codes, s) => {
      s.storage.sql.exec(
        "UPDATE codes SET expiresAt = ? WHERE code = ?",
        Date.now() - 1,
        code,
      );
    });
    expect((await claimCode(code, ip())).status).toBe(404);
  });

  it("the alarm deletes expired codes and their secrets", async () => {
    const baby = await newDevice();
    const { roomId, pairing } = await createRoom(baby);
    const { code } = await json<{ code: string }>(
      await requestCode(baby, roomId, pairing),
    );
    const stub = codesStub();
    const alarm = await runInDurableObject(stub, (_i: Codes, s) => {
      s.storage.sql.exec(
        "UPDATE codes SET expiresAt = ? WHERE code = ?",
        Date.now() - 1,
        code,
      );
      return s.storage.getAlarm();
    });
    expect(alarm).not.toBeNull();
    expect(await runDurableObjectAlarm(stub)).toBe(true);
    const rows = await runInDurableObject(stub, (_i: Codes, s) =>
      s.storage.sql
        .exec("SELECT code FROM codes WHERE code = ?", code)
        .toArray(),
    );
    expect(rows).toEqual([]);
  });

  it("validates the code format", async () => {
    for (const code of ["12345", "1234567", "abcdef", 123456, null]) {
      const res = await post(
        "/v1/codes/claim",
        { code },
        { "cf-connecting-ip": ip() },
      );
      expect(res.status, String(code)).toBe(400);
    }
  });
});
