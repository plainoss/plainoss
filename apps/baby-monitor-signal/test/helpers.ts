// Test client that behaves like the app: P-256 device keys, P1363 signatures,
// b64u encoding, the signed strings from the protocol and a WebSocket client.

import { env, exports } from "cloudflare:workers";
import { b64uEncode, claimTokenFromSecret, utf8 } from "../src/crypto";

export const BASE = "https://signal.test";

export interface TestDevice {
  id: string;
  pub: string;
  name: string;
  keys: CryptoKeyPair;
}

export function randomB64u(bytes: number): string {
  return b64uEncode(crypto.getRandomValues(new Uint8Array(bytes)));
}

export async function newDevice(name = "Phone"): Promise<TestDevice> {
  const keys = (await crypto.subtle.generateKey(
    { name: "ECDSA", namedCurve: "P-256" },
    true,
    ["sign", "verify"],
  )) as CryptoKeyPair;
  const raw = new Uint8Array(
    (await crypto.subtle.exportKey("raw", keys.publicKey)) as ArrayBuffer,
  );
  return { id: randomB64u(16), pub: b64uEncode(raw), name, keys };
}

/** WebCrypto signs in IEEE P1363 (r‖s) form, which is what the protocol expects. */
export async function sign(
  device: TestDevice,
  message: string,
): Promise<string> {
  const sig = await crypto.subtle.sign(
    { name: "ECDSA", hash: "SHA-256" },
    device.keys.privateKey,
    utf8(message),
  );
  return b64uEncode(new Uint8Array(sig));
}

export interface Pairing {
  secret: string;
  claimToken: string;
}

export async function newPairing(): Promise<Pairing> {
  const bytes = crypto.getRandomValues(new Uint8Array(32));
  return {
    secret: b64uEncode(bytes),
    claimToken: await claimTokenFromSecret(bytes),
  };
}

export function api(path: string, init?: RequestInit): Promise<Response> {
  return exports.default.fetch(new Request(BASE + path, init));
}

/** A random client address, so tests don't share rate limits unless they mean to. */
export function randomIp(): string {
  const b = crypto.getRandomValues(new Uint8Array(3));
  return `10.${b[0]}.${b[1]}.${b[2]}`;
}

export function post(
  path: string,
  body: unknown,
  headers?: Record<string, string>,
): Promise<Response> {
  return api(path, {
    method: "POST",
    headers: {
      "content-type": "application/json",
      "cf-connecting-ip": randomIp(),
      ...headers,
    },
    body: typeof body === "string" ? body : JSON.stringify(body),
  });
}

export async function json<T = Record<string, unknown>>(
  res: Response,
): Promise<T> {
  return (await res.json()) as T;
}

// ------------------------------------------------------------ signed calls

export async function createRoomRequest(
  baby: TestDevice,
  roomId: string,
  pairing: Pairing,
  ts = Date.now(),
  nonce = randomB64u(16),
) {
  return {
    roomId,
    device: { id: baby.id, pub: baby.pub, name: baby.name },
    claimToken: pairing.claimToken,
    ts,
    nonce,
    sig: await sign(
      baby,
      `bm-create-v1|${roomId}|${baby.id}|${ts}|${nonce}|${pairing.claimToken}`,
    ),
  };
}

export async function createRoom(
  baby: TestDevice,
  roomId = randomB64u(16),
): Promise<{ roomId: string; pairing: Pairing; res: Response }> {
  const pairing = await newPairing();
  const res = await post(
    "/v1/rooms",
    await createRoomRequest(baby, roomId, pairing),
  );
  return { roomId, pairing, res };
}

/** Opens (or restarts) an invite in an existing room: the same request as creating it. */
export async function invite(
  baby: TestDevice,
  roomId: string,
  pairing: Pairing,
  ts = Date.now(),
): Promise<Response> {
  return post("/v1/rooms", await createRoomRequest(baby, roomId, pairing, ts));
}

export async function requestCode(
  baby: TestDevice,
  roomId: string,
  pairing: Pairing,
  ts = Date.now(),
  nonce = randomB64u(16),
): Promise<Response> {
  return post("/v1/codes", {
    roomId,
    deviceId: baby.id,
    secret: pairing.secret,
    ts,
    nonce,
    sig: await sign(
      baby,
      `bm-code-v1|${roomId}|${baby.id}|${ts}|${nonce}|${pairing.secret}`,
    ),
  });
}

export function claimCode(
  code: string,
  ip = "198.51.100.1",
): Promise<Response> {
  return post("/v1/codes/claim", { code }, { "cf-connecting-ip": ip });
}

export async function joinRequest(
  parent: TestDevice,
  roomId: string,
  claimToken: string,
  ts = Date.now(),
  nonce = randomB64u(16),
  proof = randomB64u(32),
) {
  return {
    claimToken,
    device: { id: parent.id, pub: parent.pub, name: parent.name },
    proof,
    ts,
    nonce,
    sig: await sign(
      parent,
      `bm-join-v1|${roomId}|${parent.id}|${ts}|${nonce}|${claimToken}|${proof}`,
    ),
  };
}

export async function join(
  parent: TestDevice,
  roomId: string,
  claimToken: string,
  ts = Date.now(),
): Promise<Response> {
  return post(
    `/v1/rooms/${roomId}/join`,
    await joinRequest(parent, roomId, claimToken, ts),
  );
}

/** The baby admits a waiting parent. */
export async function approve(
  baby: TestDevice,
  roomId: string,
  target: TestDevice,
  ts = Date.now(),
  nonce = randomB64u(16),
  pub = target.pub,
): Promise<Response> {
  return post(`/v1/rooms/${roomId}/devices/${target.id}/approve`, {
    deviceId: baby.id,
    pub,
    ts,
    nonce,
    sig: await sign(
      baby,
      `bm-approve-v1|${roomId}|${baby.id}|${ts}|${nonce}|${target.id}|${pub}`,
    ),
  });
}

/** Opens a fresh invite as the baby and joins it as the parent, which then waits for approval (202). */
export async function joinWaiting(
  baby: TestDevice,
  parent: TestDevice,
  roomId: string,
): Promise<Response> {
  const pairing = await newPairing();
  const inv = await invite(baby, roomId, pairing);
  if (inv.status !== 201) throw new Error(`invite failed: ${inv.status}`);
  return join(parent, roomId, pairing.claimToken);
}

/** Opens a fresh invite, joins it as the parent and approves it as the baby. Returns the approval. */
export async function pair(
  baby: TestDevice,
  parent: TestDevice,
  roomId: string,
): Promise<Response> {
  const joined = await joinWaiting(baby, parent, roomId);
  if (joined.status !== 202) return joined;
  return approve(baby, roomId, parent);
}

export async function unpair(
  signer: TestDevice,
  roomId: string,
  targetId: string,
  ts = Date.now(),
  nonce = randomB64u(16),
): Promise<Response> {
  return api(`/v1/rooms/${roomId}/devices/${targetId}`, {
    method: "DELETE",
    headers: {
      "x-bm-device": signer.id,
      "x-bm-ts": String(ts),
      "x-bm-nonce": nonce,
      "x-bm-sig": await sign(
        signer,
        `bm-delete-v1|${roomId}|${signer.id}|${ts}|${nonce}|${targetId}`,
      ),
    },
  });
}

/** Signed GET of a room's devices. */
export async function listDevices(
  signer: TestDevice,
  roomId: string,
  ts = Date.now(),
  nonce = randomB64u(16),
): Promise<Response> {
  return api(`/v1/rooms/${roomId}/devices`, {
    method: "GET",
    headers: {
      "x-bm-device": signer.id,
      "x-bm-ts": String(ts),
      "x-bm-nonce": nonce,
      "x-bm-sig": await sign(
        signer,
        `bm-devices-v1|${roomId}|${signer.id}|${ts}|${nonce}`,
      ),
    },
  });
}

// ------------------------------------------------------------ WebSocket client

export interface WsAuth {
  ts?: number;
  nonce?: string;
  sig?: string;
  deviceId?: string;
  /** A running session's socket (the default) or one that only waits (pairing) or sends a one-off stop. */
  listening?: boolean;
}

export async function wsUrl(
  device: TestDevice,
  roomId: string,
  auth: WsAuth = {},
): Promise<string> {
  const ts = auth.ts ?? Date.now();
  const nonce = auth.nonce ?? randomB64u(16);
  const deviceId = auth.deviceId ?? device.id;
  const listening = auth.listening === false ? "0" : "1";
  const sig =
    auth.sig ??
    (await sign(
      device,
      `bm-ws-v2|${roomId}|${deviceId}|${ts}|${nonce}|${listening}`,
    ));
  const q = new URLSearchParams({
    device: deviceId,
    ts: String(ts),
    nonce,
    sig,
    listening,
  });
  return `/v1/rooms/${roomId}/ws?${q}`;
}

export function wsUpgrade(path: string): Promise<Response> {
  return api(path, { headers: { upgrade: "websocket" } });
}

export class TestSocket {
  readonly messages: unknown[] = [];
  private waiters: (() => void)[] = [];
  closeCode: number | null = null;
  readonly closed: Promise<number>;

  constructor(readonly ws: WebSocket) {
    let resolveClosed!: (code: number) => void;
    this.closed = new Promise((r) => (resolveClosed = r));
    ws.addEventListener("message", (e) => {
      const data = typeof e.data === "string" ? e.data : "<binary>";
      let parsed: unknown = data;
      try {
        parsed = JSON.parse(data);
      } catch {
        // plain text such as "pong"
      }
      this.messages.push(parsed);
      this.wake();
    });
    ws.addEventListener("close", (e) => {
      this.closeCode = e.code;
      resolveClosed(e.code);
      this.wake();
    });
    ws.accept();
  }

  private wake(): void {
    const w = this.waiters;
    this.waiters = [];
    for (const f of w) f();
  }

  send(msg: unknown): void {
    this.ws.send(typeof msg === "string" ? msg : JSON.stringify(msg));
  }

  /** Waits for (and removes) the first message matching `pred`. */
  async next<T = Record<string, unknown>>(
    pred: (m: Record<string, unknown> | string) => boolean = () => true,
    timeoutMs = 2000,
  ): Promise<T> {
    const deadline = Date.now() + timeoutMs;
    for (;;) {
      const i = this.messages.findIndex((m) =>
        pred(m as Record<string, unknown> | string),
      );
      if (i >= 0) return this.messages.splice(i, 1)[0] as T;
      const remaining = deadline - Date.now();
      if (remaining <= 0)
        throw new Error(
          `timed out waiting for message; have ${JSON.stringify(this.messages)}`,
        );
      await new Promise<void>((resolve) => {
        const t = setTimeout(resolve, remaining);
        this.waiters.push(() => {
          clearTimeout(t);
          resolve();
        });
      });
    }
  }

  nextOfType<T = Record<string, unknown>>(
    t: string,
    timeoutMs?: number,
  ): Promise<T> {
    return this.next<T>(
      (m) => typeof m === "object" && m !== null && m.t === t,
      timeoutMs,
    );
  }

  /** Asserts that no message matching `pred` arrives within `ms`. */
  async expectNone(
    pred: (m: Record<string, unknown> | string) => boolean = () => true,
    ms = 150,
  ): Promise<void> {
    await new Promise((r) => setTimeout(r, ms));
    const hit = this.messages.find((m) =>
      pred(m as Record<string, unknown> | string),
    );
    if (hit !== undefined)
      throw new Error(`unexpected message ${JSON.stringify(hit)}`);
  }

  async waitClosed(timeoutMs = 2000): Promise<number> {
    return Promise.race([
      this.closed,
      new Promise<number>((_, reject) =>
        setTimeout(() => reject(new Error("socket did not close")), timeoutMs),
      ),
    ]);
  }

  close(): void {
    try {
      this.ws.close(1000, "bye");
    } catch {
      // already closed
    }
  }
}

/** Connects (by default as a running session's socket) and waits for "welcome". */
export async function connect(
  device: TestDevice,
  roomId: string,
  auth: WsAuth = {},
): Promise<{ sock: TestSocket; welcome: Record<string, unknown> }> {
  const res = await wsUpgrade(await wsUrl(device, roomId, auth));
  if (res.status !== 101 || !res.webSocket)
    throw new Error(`ws upgrade failed: ${res.status} ${await res.text()}`);
  const sock = new TestSocket(res.webSocket);
  const welcome = await sock.nextOfType("welcome");
  return { sock, welcome };
}

/** A room with a baby and `parents` paired parents. */
export async function setupRoom(
  parents = 1,
): Promise<{ roomId: string; baby: TestDevice; parents: TestDevice[] }> {
  const baby = await newDevice("Nursery");
  const { roomId, res } = await createRoom(baby);
  if (res.status !== 201) throw new Error(`create failed: ${res.status}`);
  const list: TestDevice[] = [];
  for (let i = 0; i < parents; i++) {
    const p = await newDevice(`Parent ${i + 1}`);
    const r = await pair(baby, p, roomId);
    if (r.status !== 201) throw new Error(`join failed: ${r.status}`);
    list.push(p);
  }
  return { roomId, baby, parents: list };
}

export function roomStub(roomId: string) {
  return env.ROOM.get(env.ROOM.idFromName(roomId));
}

/** A sealed relay message for `to`, as the phones send it (the server never looks inside `box`). */
export function sealed(
  t: string,
  to: string,
  extra: Record<string, unknown> = {},
) {
  return { t, to, box: "c2VhbGVk", ...extra };
}

export function codesStub() {
  return env.CODES.get(env.CODES.idFromName("codes"));
}
