// Protocol constants, request validation and the result type that Durable
// Object RPC methods hand back to the Worker. See docs/baby-monitor-protocol.md.

import { b64uDecode } from "./crypto";

export const VERSION = "0.3.0";

export const MINUTE = 60_000;
export const HOUR = 60 * MINUTE;
export const DAY = 24 * HOUR;

export const MAX_SKEW_MS = 5 * MINUTE;
export const NONCE_TTL_MS = 10 * MINUTE;
export const INVITE_TTL_MS = 10 * MINUTE;
export const MAX_OPEN_INVITES = 3;
export const MAX_PARENTS = 5;
/** A joined parent waits this long for the baby phone's approval. */
export const PENDING_TTL_MS = 10 * MINUTE;
export const MAX_PENDING = 3;
export const ROOM_TTL_MS = 90 * DAY;
/** A room that never had an approved parent is deleted this long after it was made. */
export const UNPAIRED_ROOM_TTL_MS = DAY;
/** lastActive is persisted at most this often. */
export const TOUCH_INTERVAL_MS = DAY;
export const MAX_WS_FRAME_BYTES = 64 * 1024;
export const MAX_BODY_BYTES = 8 * 1024;
export const MAX_NAME_CHARS = 64;

export const MAX_LIVE_CODES = 100_000;
/** Live codes per room (one per open invite at most). */
export const MAX_CODES_PER_ROOM = 3;

/** Fixed windows for every rate limit. */
export const LIMIT_WINDOW_MS = 10 * MINUTE;

/**
 * A per-client rate limit: at most `perClient` per address (IPv4) or /64 (IPv6) and `perNet` per /24 (IPv4) or
 * /48 (IPv6) in each window.
 */
export interface Limit {
  bucket: string;
  perClient: number;
  perNet: number;
}

/** Every POST /v1/rooms (creating a room or opening an invite). */
export const ROOM_LIMIT: Limit = { bucket: "room", perClient: 30, perNet: 100 };
/** Every join attempt. */
export const JOIN_LIMIT: Limit = { bucket: "join", perClient: 10, perNet: 30 };
/** Failed code claims (404). */
export const CLAIM_LIMIT: Limit = {
  bucket: "claim",
  perClient: 10,
  perNet: 30,
};
/**
 * Failed claims from everyone: over it, wrong codes answer 429 (a signal to back off) but a valid code still
 * works. Guessing is bounded per client; a guessed code only gets as far as the baby phone's approval prompt.
 */
export const MAX_FAILED_CLAIMS_GLOBAL = 1000;

/**
 * Relayed messages per socket: a token bucket, far above what a session sends (a status every 0.5 s while it is
 * noisy, a few dozen ICE candidates per call). A socket that empties it is closed ([CLOSE_RATE_LIMITED]), never
 * silently starved; `leave` and the safety messages ([UNLIMITED_TYPES]) never take from it.
 */
export const RELAY_BURST = 400;
export const RELAY_PER_SECOND = 40;
/** Never rate-limited: the server's `leave`, and alerts and goodbyes, which must not be lost to a busy socket. */
export const UNLIMITED_TYPES: ReadonlySet<string> = new Set([
  "leave",
  "alert",
  "alert_end",
  "bye",
]);

export const ICE_CACHE_MS = 12 * HOUR;
export const ICE_FAILURE_RETRY_MS = MINUTE;
export const TURN_TTL_S = 86_400;
export const STUN_SERVER: IceServer = {
  urls: ["stun:stun.cloudflare.com:3478"],
};

export const CLOSE_TOO_LARGE = 1009;
export const CLOSE_REPLACED = 4001;
/** The socket didn't ping for [LIVENESS_MS]: the server counts it as gone and closes it. */
export const CLOSE_STALE = 4002;
export const CLOSE_UNPAIRED = 4003;
/** The socket sent more than its relay budget: closed rather than having its messages dropped in silence. */
export const CLOSE_RATE_LIMITED = 4004;

/**
 * A socket counts as connected only while it pinged (or connected) within this long. Clients ping every 15 s; a
 * phone that died or lost its network stops pinging long before TCP notices.
 */
export const LIVENESS_MS = 45_000;
/** How often (at most) a message that wakes the room also looks for sockets that went silent. */
export const SWEEP_INTERVAL_MS = 5_000;

export type Role = "baby" | "parent";

export interface IceServer {
  urls: string[] | string;
  username?: string;
  credential?: string;
}

/**
 * Which role may send each relayed type. Relayed messages are sealed by the phones (`box`); the server sees only
 * the type and the addressing.
 */
export const RELAY_SENDERS: ReadonlyMap<string, readonly Role[]> = new Map([
  ["hello", ["baby", "parent"]],
  ["offer", ["parent"]],
  ["answer", ["baby"]],
  ["ice", ["baby", "parent"]],
  ["hangup", ["baby", "parent"]],
  ["status", ["baby"]],
  ["alert", ["baby"]],
  ["alert_end", ["baby"]],
  ["cmd", ["parent"]],
  ["settings", ["parent"]],
  ["bye", ["baby", "parent"]],
]);

// ---------------------------------------------------------------- results

export type ErrorCode =
  | "bad_request"
  | "unauthorized"
  | "unpaired"
  | "forbidden"
  | "not_found"
  | "conflict"
  | "superseded"
  | "room_full"
  | "expired"
  | "too_large"
  | "unsupported_media_type"
  | "rate_limited"
  | "internal";

/**
 * Plain response description returned over RPC. `body` is the JSON text, so
 * the RPC type stays simple and the Worker passes it through untouched.
 */
export interface Result {
  status: number;
  body?: string;
  headers?: Record<string, string>;
}

export function ok(status: number, body?: object): Result {
  return body === undefined
    ? { status }
    : { status, body: JSON.stringify(body) };
}

export function fail(
  status: number,
  error: ErrorCode,
  message: string,
  extra?: Record<string, string | number>,
): Result {
  return { status, body: JSON.stringify({ error, message, ...extra }) };
}

export class HttpError extends Error {
  constructor(readonly result: Result) {
    super(`http ${result.status}`);
  }
}

export function badRequest(message: string): never {
  throw new HttpError(fail(400, "bad_request", message));
}

// ---------------------------------------------------------------- validation

export function isObject(v: unknown): v is Record<string, unknown> {
  return typeof v === "object" && v !== null && !Array.isArray(v);
}

/** A b64u string that decodes to exactly `len` bytes. */
export function b64uField(value: unknown, field: string, len: number): string {
  if (typeof value !== "string" || !b64uDecode(value, len)) {
    badRequest(`${field} must be ${len} bytes of base64url without padding`);
  }
  return value;
}

export const roomIdField = (v: unknown, field = "roomId") =>
  b64uField(v, field, 16);
export const deviceIdField = (v: unknown, field = "deviceId") =>
  b64uField(v, field, 16);
export const pubField = (v: unknown, field = "pub") => b64uField(v, field, 65);
export const sigField = (v: unknown, field = "sig") => b64uField(v, field, 64);
export const claimTokenField = (v: unknown, field = "claimToken") =>
  b64uField(v, field, 32);
export const secretField = (v: unknown, field = "secret") =>
  b64uField(v, field, 32);
export const nonceField = (v: unknown, field = "nonce") =>
  b64uField(v, field, 16);
export const proofField = (v: unknown, field = "proof") =>
  b64uField(v, field, 32);

/** The WebSocket's `listening` parameter: "1" for a running session's socket, "0" for any other. */
export function listeningField(value: unknown, field = "listening"): boolean {
  if (value === "1") return true;
  if (value === "0") return false;
  badRequest(`${field} must be 0 or 1`);
}

export function tsField(value: unknown, field = "ts"): number {
  const n =
    typeof value === "string" && /^\d{1,16}$/.test(value)
      ? Number(value)
      : value;
  if (typeof n !== "number" || !Number.isSafeInteger(n) || n < 0) {
    badRequest(`${field} must be a non-negative integer (Unix ms)`);
  }
  return n;
}

// Control characters, including C1 and the Unicode line/paragraph separators.
const CONTROL_RE = new RegExp("[\\u0000-\\u001f\\u007f-\\u009f\\u2028\\u2029]");

export function nameField(value: unknown, field = "name"): string {
  if (typeof value !== "string") badRequest(`${field} must be a string`);
  const name = value.trim();
  const chars = [...name].length;
  if (chars < 1 || chars > MAX_NAME_CHARS || CONTROL_RE.test(name)) {
    badRequest(
      `${field} must be 1-${MAX_NAME_CHARS} characters without control characters`,
    );
  }
  return name;
}

export interface DeviceInput {
  id: string;
  pub: string;
  name: string;
}

export function deviceField(value: unknown): DeviceInput {
  if (!isObject(value)) badRequest("device must be an object");
  return {
    id: deviceIdField(value.id, "device.id"),
    pub: pubField(value.pub, "device.pub"),
    name: nameField(value.name, "device.name"),
  };
}

export function codeField(value: unknown): string {
  if (typeof value !== "string" || !/^\d{6}$/.test(value))
    badRequest("code must be 6 digits");
  return value;
}

export function pushTokenField(value: unknown, field = "token"): string {
  if (
    typeof value !== "string" ||
    value.length < 16 ||
    value.length > 512 ||
    !/^[A-Za-z0-9_-]+$/.test(value)
  ) {
    badRequest(`${field} must be a valid push token`);
  }
  return value;
}

export function boolField(value: unknown, field: string): boolean {
  if (typeof value !== "boolean") badRequest(`${field} must be a boolean`);
  return value;
}

export function withinSkew(ts: number, now: number): boolean {
  return Math.abs(now - ts) <= MAX_SKEW_MS;
}

export function skewError(now: number): Result {
  return fail(401, "unauthorized", "timestamp outside the allowed clock skew", {
    serverTime: now,
  });
}

export const unauthorized = (message: string) =>
  fail(401, "unauthorized", message);
/**
 * The one answer for an unknown room, an unknown device and a bad signature, so a request can't tell which: a
 * paired phone (whose signatures are good) reads it as "this pairing is gone".
 */
export const unpaired = () =>
  fail(401, "unpaired", "unknown room or device, or bad signature");
export const forbidden = (message: string) => fail(403, "forbidden", message);
/**
 * A WebSocket upgrade that would replace a socket it must not: one signed earlier than the device's live socket (an
 * upgrade that arrived late, after the phone gave up on it and connected again), or one outside a session that would
 * end the device's running session. The phone retries; it is never read as "unpaired".
 */
export const superseded = (message: string) => fail(409, "superseded", message);
export const notFound = (message: string) => fail(404, "not_found", message);

export function rateLimited(
  retryAfterSeconds: number,
  message: string,
): Result {
  const r = fail(429, "rate_limited", message);
  r.headers = { "retry-after": String(retryAfterSeconds) };
  return r;
}
