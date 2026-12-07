// Per-client rate limits. One Limiter Durable Object per network (IPv4 /24, IPv6 /48), named by a hash, holding
// fixed-window counters for each client in it (IPv4 address, IPv6 /64) and for the network as a whole. Raw
// addresses are never stored, and an object deletes its counters once their window is over.

import { DurableObject } from "cloudflare:workers";
import { b64uEncode, sha256, utf8 } from "./crypto";
import { LIMIT_WINDOW_MS, type Limit } from "./protocol";

/** Who is asking, as opaque hashes: the client (address or /64) and its network (/24 or /48). */
export interface ClientKeys {
  client: string;
  net: string;
}

export class Limiter extends DurableObject<Env> {
  private readonly sql: SqlStorage;

  constructor(ctx: DurableObjectState, env: Env) {
    super(ctx, env);
    this.sql = ctx.storage.sql;
  }

  /** The table comes and goes with the counters (the alarm deletes everything). */
  private table(): void {
    this.sql.exec(
      "CREATE TABLE IF NOT EXISTS counters (key TEXT PRIMARY KEY, window INTEGER NOT NULL, count INTEGER NOT NULL)",
    );
  }

  /**
   * Counts one for `client` (and its network) unless it is over `limit`. Returns 0 when the request may go ahead,
   * else the seconds until it may. Checking and counting are one step, so requests sent at once can't all slip
   * under the limit.
   */
  async take(limit: Limit, client: string): Promise<number> {
    const now = Date.now();
    const window = windowOf(now);
    this.table();
    const clientKey = `${limit.bucket}|c|${client}`;
    const netKey = `${limit.bucket}|net`;
    if (
      this.count(clientKey, window) >= limit.perClient ||
      this.count(netKey, window) >= limit.perNet
    )
      return retryAfter(now);
    this.increment(clientKey, window);
    this.increment(netKey, window);
    await this.scheduleCleanup(window);
    return 0;
  }

  /** Takes back one [take] of this window: for limits that count only failures, once the request succeeded. */
  async giveBack(limit: Limit, client: string): Promise<void> {
    const window = windowOf(Date.now());
    this.table();
    for (const key of [`${limit.bucket}|c|${client}`, `${limit.bucket}|net`])
      this.sql.exec(
        "UPDATE counters SET count = count - 1 WHERE key = ? AND window = ? AND count > 0",
        key,
        window,
      );
  }

  private count(key: string, window: number): number {
    const row = this.sql
      .exec<{ window: number; count: number }>(
        "SELECT window, count FROM counters WHERE key = ?",
        key,
      )
      .toArray()[0];
    return row && row.window === window ? row.count : 0;
  }

  private increment(key: string, window: number): void {
    this.sql.exec(
      `INSERT INTO counters (key, window, count) VALUES (?, ?, 1)
       ON CONFLICT (key) DO UPDATE SET
         count = CASE WHEN counters.window = excluded.window THEN counters.count + 1 ELSE 1 END,
         window = excluded.window`,
      key,
      window,
    );
  }

  private async scheduleCleanup(window: number): Promise<void> {
    const due = (window + 1) * LIMIT_WINDOW_MS;
    const current = await this.ctx.storage.getAlarm();
    if (current === null || current < due) await this.ctx.storage.setAlarm(due);
  }

  async alarm(): Promise<void> {
    const window = windowOf(Date.now());
    this.table();
    this.sql.exec("DELETE FROM counters WHERE window < ?", window);
    if (this.sql.exec("SELECT 1 FROM counters LIMIT 1").toArray().length === 0)
      await this.ctx.storage.deleteAll();
    else await this.ctx.storage.setAlarm((window + 1) * LIMIT_WINDOW_MS);
  }
}

function windowOf(now: number): number {
  return Math.floor(now / LIMIT_WINDOW_MS);
}

function retryAfter(now: number): number {
  return Math.max(
    1,
    Math.ceil(((windowOf(now) + 1) * LIMIT_WINDOW_MS - now) / 1000),
  );
}

/** The Limiter for a request's network and the client's key in it. */
export async function limiterFor(
  env: Env,
  request: Request,
): Promise<{ limiter: DurableObjectStub<Limiter>; client: string }> {
  const keys = await clientKeys(request.headers.get("cf-connecting-ip") ?? "");
  return {
    limiter: env.LIMITER.get(env.LIMITER.idFromName(keys.net)),
    client: keys.client,
  };
}

/** Hashed client and network keys for an IP address (IPv4, IPv6 or IPv4-mapped IPv6). */
export async function clientKeys(ip: string): Promise<ClientKeys> {
  const { client, net } = prefixes(ip);
  return { client: await hash(client), net: await hash(net) };
}

/** The address (or /64) and network (/24 or /48) as text. Anything unparsable shares one bucket. */
export function prefixes(address: string): { client: string; net: string } {
  const ip = address.trim().toLowerCase();
  const v4 = parseV4(ip.startsWith("::ffff:") ? ip.slice(7) : ip);
  if (v4)
    return {
      client: `4:${v4.join(".")}`,
      net: `4:${v4.slice(0, 3).join(".")}/24`,
    };
  const v6 = parseV6(ip);
  if (v6) {
    const hex = v6.map((g) => g.toString(16));
    return {
      client: `6:${hex.slice(0, 4).join(":")}/64`,
      net: `6:${hex.slice(0, 3).join(":")}/48`,
    };
  }
  return { client: "unknown", net: "unknown" };
}

function parseV4(s: string): number[] | null {
  const parts = s.split(".");
  if (parts.length !== 4) return null;
  const n = parts.map((p) => (/^\d{1,3}$/.test(p) ? Number(p) : NaN));
  return n.every((x) => x >= 0 && x <= 255) ? n : null;
}

/** Eight 16-bit groups, or null. */
function parseV6(s: string): number[] | null {
  if (!/^[0-9a-f:.]+$/.test(s) || s.split("::").length > 2) return null;
  const [head, tail] = s.includes("::") ? s.split("::") : [s, null];
  const groups = (part: string | null | undefined): number[] | null => {
    if (!part) return [];
    const out: number[] = [];
    for (const g of part.split(":")) {
      if (g.includes(".")) {
        const v4 = parseV4(g);
        if (!v4) return null;
        out.push((v4[0]! << 8) | v4[1]!, (v4[2]! << 8) | v4[3]!);
      } else if (/^[0-9a-f]{1,4}$/.test(g)) out.push(parseInt(g, 16));
      else return null;
    }
    return out;
  };
  const h = groups(head);
  const t = groups(tail);
  if (!h || !t) return null;
  if (tail === null) return h.length === 8 ? h : null;
  const missing = 8 - h.length - t.length;
  return missing >= 1
    ? [...h, ...new Array<number>(missing).fill(0), ...t]
    : null;
}

async function hash(s: string): Promise<string> {
  return b64uEncode((await sha256(utf8(`bm-ip-v1|${s}`))).slice(0, 16));
}
