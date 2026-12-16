// baby-monitor-signal: pairing broker and signalling relay for the baby
// monitor app. Contract: docs/baby-monitor-protocol.md.

import { DEFAULT_BUNDLE_ID } from "./apns";
import { log, pageResponse, readJson, resultResponse } from "./http";
import { limiterFor } from "./limits";
import {
  CLAIM_LIMIT,
  HttpError,
  JOIN_LIMIT,
  ROOM_LIMIT,
  VERSION,
  badRequest,
  boolField,
  claimTokenField,
  codeField,
  deviceField,
  deviceIdField,
  fail,
  isObject,
  nonceField,
  ok,
  proofField,
  pubField,
  pushTokenField,
  rateLimited,
  roomIdField,
  secretField,
  sigField,
  tsField,
  type Limit,
  type Result,
} from "./protocol";
import type { SignedBy } from "./room";

import { PRIVACY_HTML } from "./privacy";

export { Room } from "./room";
export { Codes } from "./codes";
export { Limiter } from "./limits";

const ROOM_PATH =
  /^\/v1\/rooms\/([^/]+)\/(join|ws|devices|devices\/([^/]+)|devices\/([^/]+)\/approve|devices\/([^/]+)\/push)$/;

export default {
  async fetch(request, env): Promise<Response> {
    try {
      return await route(request, env);
    } catch (e) {
      if (e instanceof HttpError) return resultResponse(e.result);
      log("internal_error", { name: e instanceof Error ? e.name : "unknown" });
      return resultResponse(fail(500, "internal", "internal error"));
    }
  },
} satisfies ExportedHandler<Env>;

async function route(request: Request, env: Env): Promise<Response> {
  const url = new URL(request.url);
  const path = url.pathname;
  const method = request.method;

  if ((path === "/" || path === "/p") && method === "GET")
    return pageResponse(LANDING_HTML);
  if (path === "/privacy" && method === "GET")
    return pageResponse(PRIVACY_HTML);
  if (path === "/.well-known/apple-app-site-association" && method === "GET") {
    const teamId = env.APPLE_TEAM_ID?.trim() || env.APNS_TEAM_ID?.trim() || "";
    const bundleId = env.APNS_BUNDLE_ID?.trim() || DEFAULT_BUNDLE_ID;
    const appIDs = teamId ? [`${teamId}.${bundleId}`] : [];
    return new Response(
      JSON.stringify({
        applinks: {
          details: [
            {
              appIDs,
              components: [
                { "/": "/p", comment: "Baby Monitor pairing links" },
                { "/": "/p/*", comment: "Baby Monitor pairing links" },
              ],
            },
          ],
        },
      }),
      {
        status: 200,
        headers: {
          "content-type": "application/json; charset=utf-8",
          "cache-control": "public, max-age=3600",
          "strict-transport-security": "max-age=63072000; includeSubDomains",
          "x-content-type-options": "nosniff",
        },
      },
    );
  }

  if (path === "/v1/health" && method === "GET") {
    return resultResponse(
      ok(200, { ok: true, version: VERSION, serverTime: Date.now() }),
    );
  }
  if (path === "/v1/rooms" && method === "POST")
    return resultResponse(await createRoom(request, env));
  if (path === "/v1/codes" && method === "POST")
    return resultResponse(await issueCode(request, env));
  if (path === "/v1/codes/claim" && method === "POST")
    return resultResponse(await claimCode(request, env));

  const m = ROOM_PATH.exec(path);
  if (m) {
    const roomId = roomIdField(safeDecode(m[1]!));
    const room = env.ROOM.get(env.ROOM.idFromName(roomId));
    const action = m[2]!;
    if (action === "ws" && method === "GET") {
      // Auth happens in the Room before the upgrade (it holds the device keys).
      return room.fetch(request);
    }
    if (action === "join" && method === "POST") {
      const body = await jsonObject(request);
      const input = {
        roomId,
        claimToken: claimTokenField(body.claimToken),
        device: deviceField(body.device),
        proof: proofField(body.proof),
        ts: tsField(body.ts),
        nonce: nonceField(body.nonce),
        sig: sigField(body.sig),
      };
      const limited = await limit(request, env, JOIN_LIMIT);
      if (limited) return resultResponse(limited);
      return resultResponse(await room.join(input));
    }
    if (action === "devices" && method === "GET") {
      return resultResponse(
        await room.listDevices({ roomId, ...signedHeaders(request) }),
      );
    }
    if (m[5] !== undefined && method === "PUT") {
      const targetId = deviceIdField(safeDecode(m[5]), "deviceId");
      const body = await jsonObject(request);
      return resultResponse(
        await room.registerPushToken({
          roomId,
          deviceId: targetId,
          token: pushTokenField(body.token),
          sandbox: boolField(body.sandbox, "sandbox"),
          armed: boolField(body.armed, "armed"),
          ts: tsField(body.ts),
          nonce: nonceField(body.nonce),
          sig: sigField(body.sig),
        }),
      );
    }
    if (m[5] !== undefined && method === "DELETE") {
      const targetId = deviceIdField(safeDecode(m[5]), "deviceId");
      const signed = signedHeaders(request);
      if (signed.deviceId !== targetId)
        return resultResponse(fail(403, "forbidden", "device mismatch"));
      return resultResponse(
        await room.removePushToken({
          roomId,
          ...signed,
        }),
      );
    }
    if (m[4] !== undefined && method === "POST") {
      const body = await jsonObject(request);
      return resultResponse(
        await room.approve({
          roomId,
          targetId: deviceIdField(safeDecode(m[4]), "deviceId"),
          pub: pubField(body.pub),
          ...signedBody(body),
        }),
      );
    }
    if (m[3] !== undefined && method === "DELETE") {
      return resultResponse(
        await room.removeDevice({
          roomId,
          targetId: deviceIdField(safeDecode(m[3]), "deviceId"),
          ...signedHeaders(request),
        }),
      );
    }
  }
  return resultResponse(fail(404, "not_found", "no such endpoint"));
}

/** Signature fields of a JSON body. */
function signedBody(body: Record<string, unknown>): SignedBy {
  return {
    deviceId: deviceIdField(body.deviceId),
    ts: tsField(body.ts),
    nonce: nonceField(body.nonce),
    sig: sigField(body.sig),
  };
}

/** Signature headers of a GET or DELETE. */
function signedHeaders(request: Request): SignedBy {
  const h = request.headers;
  return {
    deviceId: deviceIdField(h.get("x-bm-device"), "x-bm-device"),
    ts: tsField(h.get("x-bm-ts"), "x-bm-ts"),
    nonce: nonceField(h.get("x-bm-nonce"), "x-bm-nonce"),
    sig: sigField(h.get("x-bm-sig"), "x-bm-sig"),
  };
}

/** Counts the request against a per-client limit; a 429 result when over it. */
async function limit(
  request: Request,
  env: Env,
  which: Limit,
): Promise<Result | null> {
  const { limiter, client } = await limiterFor(env, request);
  const wait = await limiter.take(which, client);
  return wait > 0
    ? rateLimited(wait, "too many requests, try again later")
    : null;
}

async function createRoom(request: Request, env: Env): Promise<Result> {
  const body = await jsonObject(request);
  const roomId = roomIdField(body.roomId);
  const input = {
    roomId,
    device: deviceField(body.device),
    claimToken: claimTokenField(body.claimToken),
    ts: tsField(body.ts),
    nonce: nonceField(body.nonce),
    sig: sigField(body.sig),
  };
  const limited = await limit(request, env, ROOM_LIMIT);
  if (limited) return limited;
  return env.ROOM.get(env.ROOM.idFromName(roomId)).createRoom(input);
}

async function issueCode(request: Request, env: Env): Promise<Result> {
  const body = await jsonObject(request);
  const roomId = roomIdField(body.roomId);
  const secret = secretField(body.secret);
  const check = await env.ROOM.get(
    env.ROOM.idFromName(roomId),
  ).checkCodeRequest({ roomId, secret, ...signedBody(body) });
  if (check.status !== 200) return check;
  const { claimToken, expiresAt } = JSON.parse(check.body!) as {
    claimToken: string;
    expiresAt: number;
  };
  return codesStub(env).issue({ roomId, claimToken, secret, expiresAt });
}

/**
 * Per-client failure limits first (a client over them is refused even with a valid code: it is the one
 * guessing); then the code itself, which works whenever it is live. Each claim is counted before it is tried and
 * taken back when it succeeds, so only failures count and claims sent at once can't outrun the limit.
 */
async function claimCode(request: Request, env: Env): Promise<Result> {
  const body = await jsonObject(request);
  const code = codeField(body.code);
  const { limiter, client } = await limiterFor(env, request);
  const wait = await limiter.take(CLAIM_LIMIT, client);
  if (wait > 0)
    return rateLimited(wait, "too many failed claims from this address");
  const result = await codesStub(env).claim(code);
  if (result.status === 200) await limiter.giveBack(CLAIM_LIMIT, client);
  return result;
}

function codesStub(env: Env) {
  return env.CODES.get(env.CODES.idFromName("codes"));
}

async function jsonObject(request: Request): Promise<Record<string, unknown>> {
  const body = await readJson(request);
  if (!isObject(body)) badRequest("body must be a JSON object");
  return body;
}

function safeDecode(segment: string): string {
  try {
    return decodeURIComponent(segment);
  } catch {
    return segment;
  }
}

/**
 * What a phone's camera app opens when it scans the pairing QR code instead of the Baby Monitor app. The pairing
 * secret is in the URL fragment, which browsers never send to the server.
 */
const LANDING_HTML = `<!doctype html><html lang="en"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>Baby Monitor</title>
<style>
:root{color-scheme:dark}
body{margin:0;min-height:100vh;display:grid;place-items:center;background:#14152e;color:#f2ede4;font:16px/1.5 system-ui,-apple-system,sans-serif}
main{max-width:30rem;padding:2rem 1.25rem}
h1{font-size:1.7rem;margin:0 0 .5rem}
p{color:#a6a3c2;margin:.5rem 0}
.moon{font-size:2.5rem;color:#f4b968}
</style></head><body><main>
<div class="moon" aria-hidden="true">☾</div>
<h1>Open Baby Monitor to pair</h1>
<p>This code pairs two phones in the free Baby Monitor app by PlainOSS. On the phone you carry, open Baby Monitor, choose “Parent phone” and scan the code from inside the app.</p>
<p>No account, no ads. Sound and video go directly between your phones, encrypted.</p>
</main></body></html>`;
