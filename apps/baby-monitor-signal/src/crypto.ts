// Encoding and crypto helpers shared by the Worker and both Durable Objects.

const encoder = new TextEncoder();

export function utf8(text: string): Uint8Array<ArrayBuffer> {
  return encoder.encode(text) as Uint8Array<ArrayBuffer>;
}

/** base64url without padding. */
export function b64uEncode(bytes: Uint8Array): string {
  let bin = "";
  for (const b of bytes) bin += String.fromCharCode(b);
  return btoa(bin).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
}

const B64U_RE = /^[A-Za-z0-9_-]*$/;

/**
 * Strict base64url decode: no padding, only the url-safe alphabet, and the
 * canonical encoding only (unused trailing bits must be zero), so one byte
 * string has exactly one textual form. Returns null on any violation or when
 * `expectedLength` does not match.
 */
export function b64uDecode(
  text: string,
  expectedLength?: number,
): Uint8Array<ArrayBuffer> | null {
  if (typeof text !== "string" || !B64U_RE.test(text) || text.length % 4 === 1)
    return null;
  let bin: string;
  try {
    bin = atob(text.replace(/-/g, "+").replace(/_/g, "/"));
  } catch {
    return null;
  }
  const bytes = new Uint8Array(bin.length);
  for (let i = 0; i < bin.length; i++) bytes[i] = bin.charCodeAt(i);
  if (expectedLength !== undefined && bytes.length !== expectedLength)
    return null;
  if (b64uEncode(bytes) !== text) return null;
  return bytes;
}

export async function sha256(
  data: Uint8Array<ArrayBuffer>,
): Promise<Uint8Array<ArrayBuffer>> {
  return new Uint8Array(await crypto.subtle.digest("SHA-256", data));
}

/** claimToken = b64u(SHA-256("bm-claim-v1" ‖ secret)). */
export async function claimTokenFromSecret(
  secret: Uint8Array,
): Promise<string> {
  const prefix = utf8("bm-claim-v1");
  const buf = new Uint8Array(prefix.length + secret.length);
  buf.set(prefix, 0);
  buf.set(secret, prefix.length);
  return b64uEncode(await sha256(buf));
}

/** Constant-time comparison of two strings (length is not secret). */
export function timingSafeEqualStr(a: string, b: string): boolean {
  const ab = utf8(a);
  const bb = utf8(b);
  if (ab.byteLength !== bb.byteLength) return false;
  return crypto.subtle.timingSafeEqual(ab, bb);
}

const ECDSA_IMPORT = { name: "ECDSA", namedCurve: "P-256" } as const;
const ECDSA_VERIFY = { name: "ECDSA", hash: "SHA-256" } as const;

/** Imports a raw uncompressed P-256 point (65 bytes). Returns null if invalid. */
export async function importPublicKey(
  raw: Uint8Array<ArrayBuffer>,
): Promise<CryptoKey | null> {
  if (raw.length !== 65 || raw[0] !== 0x04) return null;
  try {
    return await crypto.subtle.importKey("raw", raw, ECDSA_IMPORT, false, [
      "verify",
    ]);
  } catch {
    return null;
  }
}

/**
 * Verifies an IEEE P1363 (r‖s, 64 bytes) ECDSA P-256 / SHA-256 signature over
 * the UTF-8 bytes of `message`. `pub` and `sig` are b64u.
 */
export async function verifySignature(
  pub: string,
  sig: string,
  message: string,
): Promise<boolean> {
  const pubBytes = b64uDecode(pub, 65);
  const sigBytes = b64uDecode(sig, 64);
  if (!pubBytes || !sigBytes) return false;
  const key = await importPublicKey(pubBytes);
  if (!key) return false;
  try {
    return await crypto.subtle.verify(
      ECDSA_VERIFY,
      key,
      sigBytes,
      utf8(message),
    );
  } catch {
    return false;
  }
}

/** Uniform random integer in [0, max) using rejection sampling. */
export function randomInt(max: number): number {
  const limit = Math.floor(0x1_0000_0000 / max) * max;
  const buf = new Uint32Array(1);
  for (;;) {
    crypto.getRandomValues(buf);
    const v = buf[0]!;
    if (v < limit) return v % max;
  }
}

/** Uniformly random 6-digit code, zero padded. */
export function randomCode(): string {
  return randomInt(1_000_000).toString().padStart(6, "0");
}
