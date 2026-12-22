// Optional APNs alert push delivery using token-based (.p8 / ES256) authentication.
// Gracefully no-ops when APNs secrets are not configured on the Worker.

import { b64uEncode } from "./crypto";
import { log } from "./http";

export interface ApnsTokenRecord {
  token: string;
  sandbox: boolean;
  updatedAt: number;
}

export interface ApnsConfig {
  keyId: string;
  teamId: string;
  privateKeyPem: string;
  bundleId: string;
  defaultSandbox: boolean;
}

export type ApnsSendResult = "sent" | "unregistered" | "skipped" | "failed";

const DEFAULT_BUNDLE_ID = "app.plainoss.babymonitor";
const JWT_CACHE_SECONDS = 45 * 60;
const APNS_TOKEN_RE = /^[0-9a-fA-F]{32,200}$/;

export function isValidApnsToken(value: unknown): value is string {
  return (
    typeof value === "string" &&
    value.length % 2 === 0 &&
    APNS_TOKEN_RE.test(value)
  );
}

export function apnsConfigFromEnv(env: Partial<Env>): ApnsConfig | null {
  const keyId = env.APNS_KEY_ID?.trim();
  const teamId = env.APNS_TEAM_ID?.trim();
  const privateKeyPem = env.APNS_PRIVATE_KEY?.trim();
  if (!keyId || !teamId || !privateKeyPem) return null;
  return {
    keyId,
    teamId,
    privateKeyPem,
    bundleId: env.APNS_BUNDLE_ID?.trim() || DEFAULT_BUNDLE_ID,
    defaultSandbox: env.APNS_USE_SANDBOX === "true",
  };
}

let cachedJwt: { cacheKey: string; token: string; issuedAtSec: number } | null =
  null;

export function clearApnsJwtCache(): void {
  cachedJwt = null;
}

function pemToDer(pem: string): ArrayBuffer {
  const body = pem
    .replace(/-----BEGIN [A-Z ]+-----/g, "")
    .replace(/-----END [A-Z ]+-----/g, "")
    .replace(/\s+/g, "");
  const bin = atob(body);
  const bytes = new Uint8Array(bin.length);
  for (let i = 0; i < bin.length; i++) bytes[i] = bin.charCodeAt(i);
  return bytes.buffer;
}

export async function buildApnsJwt(
  cfg: ApnsConfig,
  nowSec = Math.floor(Date.now() / 1000),
): Promise<string> {
  const cacheKey = `${cfg.teamId}:${cfg.keyId}:${cfg.privateKeyPem.length}`;
  if (
    cachedJwt &&
    cachedJwt.cacheKey === cacheKey &&
    nowSec - cachedJwt.issuedAtSec < JWT_CACHE_SECONDS
  ) {
    return cachedJwt.token;
  }
  const encoder = new TextEncoder();
  const header = b64uEncode(
    encoder.encode(JSON.stringify({ alg: "ES256", kid: cfg.keyId })),
  );
  const claims = b64uEncode(
    encoder.encode(JSON.stringify({ iss: cfg.teamId, iat: nowSec })),
  );
  const signingInput = `${header}.${claims}`;
  const key = await crypto.subtle.importKey(
    "pkcs8",
    pemToDer(cfg.privateKeyPem),
    { name: "ECDSA", namedCurve: "P-256" },
    false,
    ["sign"],
  );
  const sig = new Uint8Array(
    await crypto.subtle.sign(
      { name: "ECDSA", hash: "SHA-256" },
      key,
      encoder.encode(signingInput),
    ),
  );
  const jwt = `${signingInput}.${b64uEncode(sig)}`;
  cachedJwt = { cacheKey, token: jwt, issuedAtSec: nowSec };
  return jwt;
}

export function apnsEndpoint(token: string, sandbox: boolean): string {
  const host = sandbox
    ? "https://api.sandbox.push.apple.com"
    : "https://api.push.apple.com";
  return `${host}/3/device/${token.toLowerCase()}`;
}

export async function sendApnsAlert(
  env: Partial<Env>,
  record: ApnsTokenRecord,
  fetcher: typeof fetch = fetch,
): Promise<ApnsSendResult> {
  const cfg = apnsConfigFromEnv(env);
  if (!cfg) return "skipped";
  try {
    const jwt = await buildApnsJwt(cfg);
    const payload = {
      aps: {
        alert: {
          title: "Baby Monitor",
          body: "Sound detected in the nursery.",
        },
        sound: "default",
        "interruption-level": "time-sensitive",
        "thread-id": "baby-monitor-alert",
      },
      type: "alert",
    };
    const res = await fetcher(
      apnsEndpoint(record.token, record.sandbox || cfg.defaultSandbox),
      {
        method: "POST",
        headers: {
          authorization: `bearer ${jwt}`,
          "content-type": "application/json",
          "apns-push-type": "alert",
          "apns-priority": "10",
          "apns-topic": cfg.bundleId,
        },
        body: JSON.stringify(payload),
      },
    );
    if (res.ok) return "sent";
    if (res.status === 410) return "unregistered";
    if (res.status === 400) {
      const text = await res.text().catch(() => "");
      if (text.includes("BadDeviceToken") || text.includes("Unregistered")) {
        return "unregistered";
      }
    }
    log("apns_failed", { status: res.status });
    return "failed";
  } catch {
    log("apns_error", {});
    return "failed";
  }
}

export async function hashPushToken(token: string): Promise<string> {
  const digest = new Uint8Array(
    await crypto.subtle.digest(
      "SHA-256",
      new TextEncoder().encode(token.toLowerCase()),
    ),
  );
  return b64uEncode(digest);
}
