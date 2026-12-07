import { env } from "cloudflare:workers";
import { runDurableObjectAlarm, runInDurableObject } from "cloudflare:test";
import { describe, expect, it } from "vitest";
import type { Codes } from "../src/codes";
import { clientKeys, prefixes, type Limiter } from "../src/limits";
import {
  claimCode,
  codesStub,
  createRoom,
  createRoomRequest,
  invite,
  joinRequest,
  json,
  newDevice,
  newPairing,
  post,
  requestCode,
} from "./helpers";

// Codes that are almost certainly not live (only a handful exist in this file).
const wrong = (i: number) => String(900000 + i);

async function liveCode(): Promise<string> {
  const baby = await newDevice();
  const { roomId, pairing } = await createRoom(baby);
  return (
    await json<{ code: string }>(await requestCode(baby, roomId, pairing))
  ).code;
}

async function limiterOf(ip: string) {
  const { net } = await clientKeys(ip);
  return env.LIMITER.get(env.LIMITER.idFromName(net));
}

describe("client keys", () => {
  it("an IPv4 address is a client in its /24; an IPv6 /64 is a client in its /48", () => {
    expect(prefixes("192.0.2.10")).toEqual({
      client: "4:192.0.2.10",
      net: "4:192.0.2/24",
    });
    expect(prefixes("::ffff:192.0.2.10")).toEqual(prefixes("192.0.2.10"));
    expect(prefixes("2001:db8:aa:bb:1:2:3:4")).toEqual({
      client: "6:2001:db8:aa:bb/64",
      net: "6:2001:db8:aa/48",
    });
    expect(prefixes("2001:DB8:aa:bb::9").client).toBe("6:2001:db8:aa:bb/64");
    expect(prefixes("2001:db8::1")).toEqual({
      client: "6:2001:db8:0:0/64",
      net: "6:2001:db8:0/48",
    });
    expect(prefixes("::1").client).toBe("6:0:0:0:0/64");
    for (const junk of [
      "",
      "1.2.3",
      "300.1.1.1",
      "1::2::3",
      "gggg::1",
      "unknown",
    ])
      expect(prefixes(junk), junk).toEqual({
        client: "unknown",
        net: "unknown",
      });
  });
});

describe("code claim rate limits", () => {
  it("allows 10 failed claims per address per 10 minutes, then 429 even for a valid code", async () => {
    const ip = "192.0.2.10";
    for (let i = 0; i < 10; i++)
      expect((await claimCode(wrong(i), ip)).status).toBe(404);
    const limited = await claimCode(wrong(10), ip);
    expect(limited.status).toBe(429);
    expect(await json(limited)).toMatchObject({ error: "rate_limited" });
    const retry = Number(limited.headers.get("retry-after"));
    expect(retry).toBeGreaterThanOrEqual(1);
    expect(retry).toBeLessThanOrEqual(600);
    // The guessing address is refused even a valid code, which stays claimable for others.
    const code = await liveCode();
    expect((await claimCode(code, ip)).status).toBe(429);
    expect((await claimCode(code, "198.51.100.11")).status).toBe(200);
  });

  it("one IPv6 /64 is one client, whatever its host part", async () => {
    for (let i = 0; i < 10; i++)
      expect((await claimCode(wrong(i), `2001:db8:1:2::${i + 1}`)).status).toBe(
        404,
      );
    expect((await claimCode(wrong(11), "2001:db8:1:2:ffff::1")).status).toBe(
      429,
    );
    expect((await claimCode(wrong(12), "2001:db8:1:3::1")).status).toBe(404);
  });

  it("a /24 together gets 30 failures", async () => {
    for (let i = 0; i < 30; i++)
      expect((await claimCode(wrong(i), `192.0.3.${i + 1}`)).status).toBe(404);
    expect((await claimCode(wrong(31), "192.0.3.200")).status).toBe(429);
    expect((await claimCode(wrong(32), "192.0.4.1")).status).toBe(404);
  });

  it("claims sent at once can't outrun the limit", async () => {
    const ip = "192.0.2.60";
    const answers = await Promise.all(
      Array.from({ length: 40 }, (_, i) => claimCode(wrong(i), ip)),
    );
    expect(answers.filter((r) => r.status === 404).length).toBe(10);
    expect(answers.filter((r) => r.status === 429).length).toBe(30);
  });

  it("successful claims do not count as failures", async () => {
    const ip = "192.0.2.20";
    for (let i = 0; i < 12; i++)
      expect((await claimCode(await liveCode(), ip)).status).toBe(200);
  });

  it("counters reset in the next window, and the limiter forgets them", async () => {
    const ip = "192.0.2.30";
    for (let i = 0; i < 10; i++) await claimCode(wrong(i), ip);
    expect((await claimCode(wrong(0), ip)).status).toBe(429);
    const stub = await limiterOf(ip);
    await runInDurableObject(stub, (_i: Limiter, s) => {
      s.storage.sql.exec("UPDATE counters SET window = window - 1");
    });
    expect((await claimCode(wrong(0), ip)).status).toBe(404);
    await runInDurableObject(stub, (_i: Limiter, s) => {
      s.storage.sql.exec("UPDATE counters SET window = window - 1");
    });
    expect(await runDurableObjectAlarm(stub)).toBe(true);
    const tables = await runInDurableObject(stub, (_i: Limiter, s) =>
      s.storage.sql
        .exec(
          "SELECT name FROM sqlite_master WHERE type = 'table' AND name NOT LIKE '_cf%'",
        )
        .toArray(),
    );
    expect(tables).toEqual([]);
  });

  it("stores hashed client keys, never raw addresses", async () => {
    const ip = "192.0.2.40";
    await claimCode(wrong(1), ip);
    const keys = await runInDurableObject(
      await limiterOf(ip),
      (_i: Limiter, s) =>
        s.storage.sql
          .exec<{ key: string }>("SELECT key FROM counters")
          .toArray()
          .map((r) => r.key),
    );
    expect(keys.length).toBe(2);
    expect(keys.some((k) => k.includes("192.0.2"))).toBe(false);
  });

  it("over 1000 failures globally, wrong codes get 429 but a valid code still works", async () => {
    await runInDurableObject(codesStub(), (_i: Codes, s) => {
      const window = Math.floor(Date.now() / 600_000);
      s.storage.sql.exec(
        "INSERT INTO failed_claims (window, count) VALUES (?, 999) ON CONFLICT (window) DO UPDATE SET count = 999",
        window,
      );
    });
    expect((await claimCode(wrong(1), "192.0.5.50")).status).toBe(404); // the 1000th failure
    const res = await claimCode(wrong(2), "192.0.6.51");
    expect(res.status).toBe(429);
    expect(res.headers.get("retry-after")).not.toBeNull();
    expect((await claimCode(await liveCode(), "192.0.7.52")).status).toBe(200);
  });
});

describe("room and join limits", () => {
  it("30 room requests per address per 10 minutes", async () => {
    const ip = "198.51.100.30";
    const baby = await newDevice();
    const { roomId } = await createRoom(baby);
    for (let i = 0; i < 30; i++) {
      const res = await post(
        "/v1/rooms",
        await createRoomRequest(baby, roomId, await newPairing()),
        {
          "cf-connecting-ip": ip,
        },
      );
      expect(res.status, String(i)).toBe(201);
    }
    const limited = await post(
      "/v1/rooms",
      await createRoomRequest(baby, roomId, await newPairing()),
      {
        "cf-connecting-ip": ip,
      },
    );
    expect(limited.status).toBe(429);
    expect(limited.headers.get("retry-after")).not.toBeNull();
  });

  it("10 joins per address per 10 minutes", async () => {
    const ip = "2001:db8:77:1::5";
    const baby = await newDevice();
    const { roomId } = await createRoom(baby);
    const p = await newPairing();
    await invite(baby, roomId, p);
    // Each attempt counts, whatever the answer.
    for (let i = 0; i < 10; i++) {
      const res = await post(
        `/v1/rooms/${roomId}/join`,
        await joinRequest(
          await newDevice(),
          roomId,
          (await newPairing()).claimToken,
        ),
        { "cf-connecting-ip": ip },
      );
      expect(res.status).toBe(404);
    }
    const limited = await post(
      `/v1/rooms/${roomId}/join`,
      await joinRequest(await newDevice(), roomId, p.claimToken),
      {
        "cf-connecting-ip": ip,
      },
    );
    expect(limited.status).toBe(429);
  });
});
