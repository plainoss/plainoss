// Codes Durable Object: a single instance (idFromName("codes")) mapping live 6-digit codes to { roomId, secret }
// plus the global failed-claim counter. Per-client limits live in the Limiter objects. Its only alarm fires at the
// next code expiry or counter window end.

import { DurableObject } from "cloudflare:workers";
import { randomCode, timingSafeEqualStr } from "./crypto";
import { log } from "./http";
import {
  LIMIT_WINDOW_MS,
  MAX_CODES_PER_ROOM,
  MAX_FAILED_CLAIMS_GLOBAL,
  MAX_LIVE_CODES,
  fail,
  notFound,
  ok,
  rateLimited,
  type Result,
} from "./protocol";

export interface IssueInput {
  roomId: string;
  claimToken: string;
  secret: string;
  expiresAt: number;
}

interface CodeRow {
  code: string;
  roomId: string;
  claimToken: string;
  secret: string;
  expiresAt: number;
  [key: string]: SqlStorageValue;
}

export class Codes extends DurableObject<Env> {
  private readonly sql: SqlStorage;

  constructor(ctx: DurableObjectState, env: Env) {
    super(ctx, env);
    this.sql = ctx.storage.sql;
    this.sql.exec(`
      CREATE TABLE IF NOT EXISTS codes (
        code TEXT PRIMARY KEY, roomId TEXT NOT NULL, claimToken TEXT NOT NULL,
        secret TEXT NOT NULL, expiresAt INTEGER NOT NULL);
      CREATE INDEX IF NOT EXISTS codes_invite ON codes (roomId, claimToken);
      CREATE INDEX IF NOT EXISTS codes_exp ON codes (expiresAt);
      CREATE TABLE IF NOT EXISTS failed_claims (window INTEGER PRIMARY KEY, count INTEGER NOT NULL);
    `);
  }

  /** Stores a code for an open invite. Re-issuing for the same invite returns the same code. */
  async issue(input: IssueInput): Promise<Result> {
    const now = Date.now();
    this.purge(now);
    const existing = this.sql
      .exec<CodeRow>(
        "SELECT * FROM codes WHERE roomId = ? AND claimToken = ?",
        input.roomId,
        input.claimToken,
      )
      .toArray()[0];
    if (existing) {
      // Same invite, same secret: hand back the live code (expiry may have been extended).
      if (!timingSafeEqualStr(existing.secret, input.secret))
        return fail(409, "conflict", "invite secret mismatch");
      this.sql.exec(
        "UPDATE codes SET expiresAt = ? WHERE code = ?",
        input.expiresAt,
        existing.code,
      );
      await this.scheduleAlarm(now);
      return ok(201, { code: existing.code, expiresAt: input.expiresAt });
    }
    const forRoom = this.sql
      .exec<{ n: number }>(
        "SELECT COUNT(*) AS n FROM codes WHERE roomId = ?",
        input.roomId,
      )
      .one().n;
    if (forRoom >= MAX_CODES_PER_ROOM)
      return fail(
        409,
        "conflict",
        `a room has at most ${MAX_CODES_PER_ROOM} live codes`,
      );
    const live = this.sql
      .exec<{ n: number }>("SELECT COUNT(*) AS n FROM codes")
      .one().n;
    if (live >= MAX_LIVE_CODES)
      return rateLimited(60, "too many live codes, try again shortly");
    let code: string | null = null;
    for (let attempt = 0; attempt < 32 && code === null; attempt++) {
      const candidate = randomCode();
      if (
        this.sql.exec("SELECT 1 FROM codes WHERE code = ?", candidate).toArray()
          .length === 0
      )
        code = candidate;
    }
    if (code === null)
      return rateLimited(60, "could not allocate a code, try again shortly");
    this.sql.exec(
      "INSERT INTO codes (code, roomId, claimToken, secret, expiresAt) VALUES (?, ?, ?, ?, ?)",
      code,
      input.roomId,
      input.claimToken,
      input.secret,
      input.expiresAt,
    );
    await this.scheduleAlarm(now);
    log("code_issued");
    return ok(201, { code, expiresAt: input.expiresAt });
  }

  /**
   * Claims a code once. A live code always works (the per-client limits were checked before). Unknown, used and
   * expired codes answer 404 and count as failures; over the global failure count they answer 429 instead.
   */
  async claim(code: string): Promise<Result> {
    const now = Date.now();
    const row = this.sql
      .exec<CodeRow>("SELECT * FROM codes WHERE code = ?", code)
      .toArray()[0];
    if (row && row.expiresAt > now) {
      this.sql.exec("DELETE FROM codes WHERE code = ?", code);
      log("code_claimed");
      return ok(200, { roomId: row.roomId, secret: row.secret });
    }
    if (row) this.sql.exec("DELETE FROM codes WHERE code = ?", code);
    const window = Math.floor(now / LIMIT_WINDOW_MS);
    this.sql.exec(
      `INSERT INTO failed_claims (window, count) VALUES (?, 1)
       ON CONFLICT (window) DO UPDATE SET count = count + 1`,
      window,
    );
    await this.scheduleAlarm(now);
    const failures = this.sql
      .exec<{ count: number }>(
        "SELECT count FROM failed_claims WHERE window = ?",
        window,
      )
      .one().count;
    if (failures > MAX_FAILED_CLAIMS_GLOBAL) {
      if (failures === MAX_FAILED_CLAIMS_GLOBAL + 1) log("claim_flood");
      return rateLimited(
        Math.max(1, Math.ceil(((window + 1) * LIMIT_WINDOW_MS - now) / 1000)),
        "too many failed claims, try again later",
      );
    }
    return notFound("unknown or expired code");
  }

  /**
   * Deletes the codes of a room's invites that are gone (trimmed, consumed or expired), or with `claimTokens`
   * omitted, all codes of the room (it was deleted).
   */
  async revoke(roomId: string, claimTokens?: string[]): Promise<void> {
    if (claimTokens === undefined) {
      this.sql.exec("DELETE FROM codes WHERE roomId = ?", roomId);
      return;
    }
    for (const token of claimTokens)
      this.sql.exec(
        "DELETE FROM codes WHERE roomId = ? AND claimToken = ?",
        roomId,
        token,
      );
  }

  /** Deletes expired codes (and their secrets) and stale failure counters. */
  private purge(now: number): void {
    this.sql.exec("DELETE FROM codes WHERE expiresAt <= ?", now);
    this.sql.exec(
      "DELETE FROM failed_claims WHERE window < ?",
      Math.floor(now / LIMIT_WINDOW_MS),
    );
  }

  /** Arms the alarm for the next code expiry or counter window end, whichever is first. */
  private async scheduleAlarm(now: number): Promise<void> {
    const nextCode = this.sql
      .exec<{ t: number | null }>("SELECT MIN(expiresAt) AS t FROM codes")
      .one().t;
    const hasFailures =
      this.sql.exec("SELECT 1 FROM failed_claims LIMIT 1").toArray().length > 0;
    const windowEnd = (Math.floor(now / LIMIT_WINDOW_MS) + 1) * LIMIT_WINDOW_MS;
    const candidates = [nextCode, hasFailures ? windowEnd : null].filter(
      (t): t is number => typeof t === "number",
    );
    if (candidates.length === 0) {
      await this.ctx.storage.deleteAlarm();
      return;
    }
    const due = Math.max(Math.min(...candidates), now + 1);
    const current = await this.ctx.storage.getAlarm();
    if (current === null || current > due) await this.ctx.storage.setAlarm(due);
  }

  async alarm(): Promise<void> {
    const now = Date.now();
    this.purge(now);
    await this.scheduleAlarm(now);
  }
}
