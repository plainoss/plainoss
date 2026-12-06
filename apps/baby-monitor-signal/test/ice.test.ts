import { runInDurableObject } from "cloudflare:test";
import { describe, expect, it, vi } from "vitest";
import { fetchTurnServers, turnConfigFromEnv } from "../src/ice";
import type { Room } from "../src/room";
import { connect, roomStub, setupRoom } from "./helpers";

const STUN = { urls: ["stun:stun.cloudflare.com:3478"] };
const TURN = {
  urls: [
    "turn:turn.cloudflare.com:3478?transport=udp",
    "turns:turn.cloudflare.com:443?transport=tcp",
  ],
  username: "user",
  credential: "cred",
};
const turnResponse = () =>
  new Response(JSON.stringify({ iceServers: [STUN, TURN] }), {
    status: 201,
    headers: { "content-type": "application/json" },
  });

describe("turn config", () => {
  it("needs both secrets", () => {
    expect(turnConfigFromEnv({})).toBeNull();
    expect(turnConfigFromEnv({ TURN_KEY_ID: "id" })).toBeNull();
    expect(
      turnConfigFromEnv({ TURN_KEY_ID: "id", TURN_KEY_API_TOKEN: " " }),
    ).toBeNull();
    expect(
      turnConfigFromEnv({ TURN_KEY_ID: "id", TURN_KEY_API_TOKEN: "tok" }),
    ).toEqual({ keyId: "id", apiToken: "tok" });
  });
});

describe("fetchTurnServers", () => {
  it("calls the Realtime API with the key, token and a 24 h ttl", async () => {
    const fetchMock = vi.fn(async (_url: string, _init?: RequestInit) =>
      turnResponse(),
    );
    expect(
      await fetchTurnServers(
        { keyId: "key/1", apiToken: "secret-token" },
        fetchMock,
      ),
    ).toEqual([TURN]);
    const [url, init] = fetchMock.mock.calls[0]!;
    expect(url).toBe(
      "https://rtc.live.cloudflare.com/v1/turn/keys/key%2F1/credentials/generate-ice-servers",
    );
    expect(init?.method).toBe("POST");
    expect(new Headers(init?.headers).get("authorization")).toBe(
      "Bearer secret-token",
    );
    expect(JSON.parse(init?.body as string)).toEqual({ ttl: 86400 });
  });

  it("throws on HTTP errors and malformed responses, without leaking the token", async () => {
    const cfg = { keyId: "k", apiToken: "secret-token" };
    for (const res of [
      new Response("nope", { status: 401 }),
      new Response("{}", { status: 201 }),
      new Response(JSON.stringify({ iceServers: [STUN] }), { status: 201 }),
      new Response("not json", { status: 201 }),
    ]) {
      const err = await fetchTurnServers(cfg, async () => res).catch(
        (e: Error) => e,
      );
      expect(err).toBeInstanceOf(Error);
      expect(String(err)).not.toContain("secret-token");
    }
  });
});

describe("iceServers in welcome", () => {
  it("is STUN only without TURN secrets", async () => {
    const { roomId, baby } = await setupRoom(0);
    const { sock, welcome } = await connect(baby, roomId);
    expect(welcome.iceServers).toEqual([STUN]);
    sock.close();
  });

  it("adds TURN servers when configured and caches them", async () => {
    const { roomId, baby, parents } = await setupRoom(1);
    const fetchMock = vi.fn(async () => turnResponse());
    await runInDurableObject(roomStub(roomId), (room: Room) => {
      room.turn = { keyId: "k", apiToken: "t" };
      room.iceFetch = fetchMock;
    });
    const a = await connect(baby, roomId);
    expect(a.welcome.iceServers).toEqual([STUN, TURN]);
    const b = await connect(parents[0]!, roomId);
    expect(b.welcome.iceServers).toEqual([STUN, TURN]);
    expect(fetchMock).toHaveBeenCalledTimes(1);
    a.sock.close();
    b.sock.close();
  });

  it("refreshes after 12 h", async () => {
    const { roomId, baby } = await setupRoom(0);
    const fetchMock = vi.fn(async () => turnResponse());
    const stub = roomStub(roomId);
    await runInDurableObject(stub, (room: Room) => {
      room.turn = { keyId: "k", apiToken: "t" };
      room.iceFetch = fetchMock;
    });
    (await connect(baby, roomId)).sock.close();
    await runInDurableObject(stub, (room: Room, s) => {
      const r = room as unknown as { iceCache: { exp: number } };
      r.iceCache.exp = Date.now() - 1;
      s.storage.sql.exec("DELETE FROM meta WHERE k = 'ice'");
    });
    (await connect(baby, roomId)).sock.close();
    expect(fetchMock).toHaveBeenCalledTimes(2);
  });

  it("falls back to STUN only when the TURN call fails", async () => {
    const { roomId, baby } = await setupRoom(0);
    await runInDurableObject(roomStub(roomId), (room: Room) => {
      room.turn = { keyId: "k", apiToken: "t" };
      room.iceFetch = async () => new Response("down", { status: 503 });
    });
    const { sock, welcome } = await connect(baby, roomId);
    expect(welcome.iceServers).toEqual([STUN]);
    sock.close();
  });
});
