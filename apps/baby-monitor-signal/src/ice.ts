// ICE server list: Cloudflare STUN always, plus Cloudflare Realtime TURN
// credentials when TURN_KEY_ID / TURN_KEY_API_TOKEN are configured.

import { STUN_SERVER, TURN_TTL_S, type IceServer } from "./protocol";

export type FetchLike = (
  input: string,
  init?: RequestInit,
) => Promise<Response>;

export interface TurnConfig {
  keyId: string;
  apiToken: string;
}

export function turnConfigFromEnv(env: {
  TURN_KEY_ID?: string;
  TURN_KEY_API_TOKEN?: string;
}): TurnConfig | null {
  const keyId = env.TURN_KEY_ID?.trim();
  const apiToken = env.TURN_KEY_API_TOKEN?.trim();
  return keyId && apiToken ? { keyId, apiToken } : null;
}

const TURN_TIMEOUT_MS = 5_000;

function isIceServer(v: unknown): v is IceServer {
  if (typeof v !== "object" || v === null) return false;
  const s = v as Record<string, unknown>;
  const urlsOk =
    typeof s.urls === "string" ||
    (Array.isArray(s.urls) &&
      s.urls.length > 0 &&
      s.urls.every((u) => typeof u === "string"));
  return (
    urlsOk &&
    (s.username === undefined || typeof s.username === "string") &&
    (s.credential === undefined || typeof s.credential === "string")
  );
}

/**
 * Asks Cloudflare Realtime for TURN credentials. Returns only the servers that
 * carry credentials (STUN is added by the caller). Throws on any failure; the
 * error message never includes the API token or the response body.
 */
export async function fetchTurnServers(
  turn: TurnConfig,
  fetchImpl: FetchLike,
): Promise<IceServer[]> {
  const url = `https://rtc.live.cloudflare.com/v1/turn/keys/${encodeURIComponent(turn.keyId)}/credentials/generate-ice-servers`;
  const res = await fetchImpl(url, {
    method: "POST",
    headers: {
      authorization: `Bearer ${turn.apiToken}`,
      "content-type": "application/json",
    },
    body: JSON.stringify({ ttl: TURN_TTL_S }),
    signal: AbortSignal.timeout(TURN_TIMEOUT_MS),
  });
  if (!res.ok) {
    await res.body?.cancel();
    throw new Error(`turn credentials: HTTP ${res.status}`);
  }
  const data: unknown = await res.json();
  const list =
    typeof data === "object" && data !== null
      ? (data as { iceServers?: unknown }).iceServers
      : undefined;
  if (!Array.isArray(list))
    throw new Error("turn credentials: malformed response");
  const turnServers = list
    .filter(isIceServer)
    .filter((s) => s.username && s.credential);
  if (turnServers.length === 0)
    throw new Error("turn credentials: no TURN servers in response");
  return turnServers.map((s) => ({
    urls: s.urls,
    username: s.username,
    credential: s.credential,
  }));
}

export function withStun(turnServers: IceServer[]): IceServer[] {
  return [STUN_SERVER, ...turnServers];
}
