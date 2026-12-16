// Apple Push Notification service (APNs) JWT signing (ES256 WebCrypto) and HTTP/2 delivery.
// Sends zero-PII localized payloads (`loc-key`) so the server never exposes baby names or room details.

import { b64uEncode, utf8 } from "./crypto";
import type { FetchLike } from "./ice";

export const DEFAULT_BUNDLE_ID = "app.plainoss.babymonitor";
/** APNs allows provider tokens up to 60 minutes; refresh after 50 minutes. */
export const APNS_JWT_TTL_S = 50 * 60;

export type PushAlertKind = "alert" | "connection_lost";

export interface ApnsConfig {
  privateKey: string;
  keyId: string;
  teamId: string;
  bundleId: string;
}

export interface ApnsSendResult {
  ok: boolean;
  status: number;
  invalidToken: boolean;
}

export function apnsConfigFromEnv(env: Env): ApnsConfig | null {
  const privateKey = env.APNS_PRIVATE_KEY?.trim();
  const keyId = env.APNS_KEY_ID?.trim();
  const teamId = env.APNS_TEAM_ID?.trim();
  if (!privateKey || !keyId || !teamId) return null;
  const bundleId = env.APNS_BUNDLE_ID?.trim() || DEFAULT_BUNDLE_ID;
  return { privateKey, keyId, teamId, bundleId };
}

function decodePkcs8Pem(pemOrBase64: string): Uint8Array<ArrayBuffer> {
  const stripped = pemOrBase64
    .replace(/-----BEGIN [^-]+-----/g, "")
    .replace(/-----END [^-]+-----/g, "")
    .replace(/\\n/g, "")
    .replace(/\s+/g, "");
  const bin = atob(stripped);
  const bytes = new Uint8Array(bin.length);
  for (let i = 0; i < bin.length; i++) bytes[i] = bin.charCodeAt(i);
  return bytes;
}

interface CachedJwt {
  cacheKey: string;
  token: string;
  expSec: number;
  cryptoKey: CryptoKey;
}

let cachedJwt: CachedJwt | null = null;

/** Clears the in-memory JWT cache (used in tests). */
export function resetApnsJwtCache(): void {
  cachedJwt = null;
}

/**
 * Creates or returns a cached ES256 provider JWT for APNs (`~50 min` lifetime).
 * Uses WebCrypto ECDSA P-256 + SHA-256 (which directly outputs IEEE P1363 r‖s for ES256).
 */
export async function getApnsJwt(
  config: ApnsConfig,
  nowMs = Date.now(),
): Promise<string> {
  const nowSec = Math.floor(nowMs / 1000);
  const cacheKey = `${config.keyId}|${config.teamId}|${config.privateKey}`;
  if (
    cachedJwt &&
    cachedJwt.cacheKey === cacheKey &&
    nowSec < cachedJwt.expSec
  ) {
    return cachedJwt.token;
  }

  const cryptoKey =
    cachedJwt && cachedJwt.cacheKey === cacheKey
      ? cachedJwt.cryptoKey
      : await crypto.subtle.importKey(
          "pkcs8",
          decodePkcs8Pem(config.privateKey),
          { name: "ECDSA", namedCurve: "P-256" },
          false,
          ["sign"],
        );

  const header = b64uEncode(
    utf8(JSON.stringify({ alg: "ES256", kid: config.keyId })),
  );
  const claims = b64uEncode(
    utf8(JSON.stringify({ iss: config.teamId, iat: nowSec })),
  );
  const signingInput = `${header}.${claims}`;
  const sigBuf = await crypto.subtle.sign(
    { name: "ECDSA", hash: "SHA-256" },
    cryptoKey,
    utf8(signingInput),
  );
  const token = `${signingInput}.${b64uEncode(new Uint8Array(sigBuf))}`;
  cachedJwt = {
    cacheKey,
    token,
    expSec: nowSec + APNS_JWT_TTL_S,
    cryptoKey,
  };
  return token;
}

/** Zero-PII localized APNs payload resolved by iOS from `Localizable.xcstrings`. */
export function buildApnsPayload(kind: PushAlertKind, roomId: string): string {
  const alert =
    kind === "connection_lost"
      ? { "title-loc-key": "lost_title", "loc-key": "lost_body" }
      : { "title-loc-key": "alert_sound", "loc-key": "alert_body" };
  return JSON.stringify({
    aps: {
      alert,
      sound: "alarm.caf",
      "interruption-level": "time-sensitive",
      "relevance-score": 1.0,
      "thread-id": "bm.alerts",
    },
    kind,
    roomId,
  });
}

export async function sendApnsPush(
  config: ApnsConfig,
  params: {
    token: string;
    sandbox: boolean;
    kind: PushAlertKind;
    roomId: string;
  },
  apnsFetch: FetchLike = (input, init) => fetch(input, init),
  nowMs = Date.now(),
): Promise<ApnsSendResult> {
  const host = params.sandbox
    ? "api.sandbox.push.apple.com"
    : "api.push.apple.com";
  const jwt = await getApnsJwt(config, nowMs);
  const expSec = Math.floor(nowMs / 1000) + 300;
  const response = await apnsFetch(`https://${host}/3/device/${params.token}`, {
    method: "POST",
    headers: {
      authorization: `bearer ${jwt}`,
      "apns-topic": config.bundleId,
      "apns-push-type": "alert",
      "apns-priority": "10",
      "apns-expiration": String(expSec),
      "content-type": "application/json",
    },
    body: buildApnsPayload(params.kind, params.roomId),
  });
  const invalidToken = response.status === 410 || response.status === 400;
  return {
    ok: response.ok,
    status: response.status,
    invalidToken,
  };
}
