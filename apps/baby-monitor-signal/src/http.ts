// HTTP helpers: JSON responses, security headers, bounded body reading and structured logging.

import { MAX_BODY_BYTES, fail, HttpError, type Result } from "./protocol";

/** On every response. No CORS headers anywhere: browsers may not call the API from other sites. */
const COMMON_HEADERS: Record<string, string> = {
  "strict-transport-security": "max-age=63072000; includeSubDomains",
  "x-content-type-options": "nosniff",
  "referrer-policy": "no-referrer",
};

/** The two HTML pages: inline styles only, no scripts, never framed. */
const PAGE_HEADERS: Record<string, string> = {
  ...COMMON_HEADERS,
  "content-type": "text/html; charset=utf-8",
  "cache-control": "public, max-age=3600",
  "content-security-policy":
    "default-src 'none'; style-src 'unsafe-inline'; base-uri 'none'; form-action 'none'; frame-ancestors 'none'",
  "x-frame-options": "DENY",
};

export function resultResponse(result: Result): Response {
  const headers = new Headers({
    ...COMMON_HEADERS,
    "cache-control": "no-store",
    ...result.headers,
  });
  if (result.body === undefined)
    return new Response(null, { status: result.status, headers });
  headers.set("content-type", "application/json; charset=utf-8");
  return new Response(result.body, { status: result.status, headers });
}

export function pageResponse(html: string): Response {
  return new Response(html, { headers: PAGE_HEADERS });
}

/** Structured log line. Never pass secrets, SDPs, ids or request bodies. */
export function log(
  event: string,
  fields?: Record<string, string | number | boolean>,
): void {
  console.log(JSON.stringify({ event, ...fields }));
}

/**
 * Reads and parses a JSON body of at most MAX_BODY_BYTES. The content type must be JSON, so a browser on another
 * site can't send one without a CORS preflight (which this server never grants).
 */
export async function readJson(request: Request): Promise<unknown> {
  const type = request.headers.get("content-type") ?? "";
  if (type.split(";")[0]!.trim().toLowerCase() !== "application/json")
    throw new HttpError(
      fail(
        415,
        "unsupported_media_type",
        "content-type must be application/json",
      ),
    );
  const declared = request.headers.get("content-length");
  if (declared !== null && Number(declared) > MAX_BODY_BYTES)
    throw new HttpError(tooLarge());
  if (!request.body)
    throw new HttpError(fail(400, "bad_request", "missing JSON body"));
  const reader = request.body.getReader();
  const chunks: Uint8Array[] = [];
  let total = 0;
  for (;;) {
    const { done, value } = await reader.read();
    if (done) break;
    total += value.byteLength;
    if (total > MAX_BODY_BYTES) {
      await reader.cancel();
      throw new HttpError(tooLarge());
    }
    chunks.push(value);
  }
  const bytes = new Uint8Array(total);
  let offset = 0;
  for (const c of chunks) {
    bytes.set(c, offset);
    offset += c.byteLength;
  }
  try {
    return JSON.parse(
      new TextDecoder("utf-8", { fatal: true, ignoreBOM: false }).decode(bytes),
    );
  } catch {
    throw new HttpError(
      fail(400, "bad_request", "body must be valid UTF-8 JSON"),
    );
  }
}

function tooLarge(): Result {
  return fail(413, "too_large", `body must be at most ${MAX_BODY_BYTES} bytes`);
}
