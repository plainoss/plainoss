// Room Durable Object: one per roomId (idFromName). Holds the room's devices, parents waiting for the baby phone's
// approval, open invites and request nonces in SQLite, terminates hibernatable WebSockets and relays the phones'
// sealed messages between the baby and its parents.

import { DurableObject } from "cloudflare:workers";
import {
  apnsConfigFromEnv,
  sendApnsPush,
  type ApnsConfig,
  type PushAlertKind,
} from "./apns";
import {
  b64uDecode,
  claimTokenFromSecret,
  timingSafeEqualStr,
  verifySignature,
} from "./crypto";
import { log, resultResponse } from "./http";
import {
  fetchTurnServers,
  turnConfigFromEnv,
  withStun,
  type FetchLike,
  type TurnConfig,
} from "./ice";
import {
  CLOSE_RATE_LIMITED,
  CLOSE_REPLACED,
  CLOSE_STALE,
  CLOSE_TOO_LARGE,
  CLOSE_UNPAIRED,
  ICE_CACHE_MS,
  ICE_FAILURE_RETRY_MS,
  INVITE_TTL_MS,
  LIVENESS_MS,
  MAX_OPEN_INVITES,
  MAX_PARENTS,
  MAX_PENDING,
  MAX_WS_FRAME_BYTES,
  NONCE_TTL_MS,
  PENDING_TTL_MS,
  RELAY_BURST,
  RELAY_PER_SECOND,
  RELAY_SENDERS,
  ROOM_TTL_MS,
  STUN_SERVER,
  SWEEP_INTERVAL_MS,
  TOUCH_INTERVAL_MS,
  UNLIMITED_TYPES,
  UNPAIRED_ROOM_TTL_MS,
  deviceIdField,
  fail,
  forbidden,
  HttpError,
  isObject,
  listeningField,
  nonceField,
  notFound,
  ok,
  roomIdField,
  sigField,
  skewError,
  superseded,
  tsField,
  unauthorized,
  unpaired,
  withinSkew,
  type DeviceInput,
  type IceServer,
  type Result,
  type Role,
} from "./protocol";

interface DeviceRow {
  id: string;
  role: Role;
  pub: string;
  name: string;
  addedAt: number;
  lastSeen: number;
  [key: string]: SqlStorageValue;
}

/** A parent that joined with an invite and waits for the baby phone to approve it. */
interface PendingRow {
  id: string;
  pub: string;
  name: string;
  claimToken: string;
  /** The joining phone's proof that it holds the invite's pair key; only the baby phone can check it. */
  proof: string;
  expiresAt: number;
  [key: string]: SqlStorageValue;
}

interface Attachment {
  id: string;
  role: Role;
  /**
   * The socket of a running session (the baby phone listening, a parent monitoring), not one that only waits for
   * pairing requests or sends a one-off stop. Only such a socket makes a device count as listening.
   */
  listening?: boolean;
  /** When it connected (server clock): it counts as alive until it pings, from then on per ping. */
  at?: number;
  /**
   * When the phone signed its upgrade (the phone's clock, as signed): upgrades can arrive out of order, and one signed
   * before the device's live socket never replaces it.
   */
  ts?: number;
  /** Set right before the server closes the socket on purpose. */
  closing?: "replaced" | "unpaired" | "stale" | "limited";
  /** The device said it is leaving on this socket (`leave`): it is stopping on purpose. */
  bye?: boolean;
}

/** Where a device stands: connected at all, and in a running session. */
interface Presence {
  online: boolean;
  listening: boolean;
}

const OFFLINE: Presence = { online: false, listening: false };

/** Signed by a device: who, when, a one-off nonce and the signature. */
export interface SignedBy {
  deviceId: string;
  ts: number;
  nonce: string;
  sig: string;
}

export interface CreateRoomInput {
  roomId: string;
  device: DeviceInput;
  claimToken: string;
  ts: number;
  nonce: string;
  sig: string;
}

export interface CodeCheckInput extends SignedBy {
  roomId: string;
  secret: string;
}

export interface JoinInput {
  roomId: string;
  claimToken: string;
  device: DeviceInput;
  proof: string;
  ts: number;
  nonce: string;
  sig: string;
}

export interface ListInput extends SignedBy {
  roomId: string;
}

export interface RemoveInput extends SignedBy {
  roomId: string;
  targetId: string;
}

export interface ApproveInput extends SignedBy {
  roomId: string;
  targetId: string;
  pub: string;
}

export interface PushRegisterInput extends SignedBy {
  roomId: string;
  token: string;
  sandbox: boolean;
  armed: boolean;
}

export interface PushDeleteInput extends SignedBy {
  roomId: string;
}

interface PushTokenRow {
  deviceId: string;
  token: string;
  sandbox: number;
  armed: number;
  lostNotified: number;
  updatedAt: number;
  [key: string]: SqlStorageValue;
}

const SCHEMA = `
CREATE TABLE meta (k TEXT PRIMARY KEY, v TEXT NOT NULL);
CREATE TABLE devices (
  id TEXT PRIMARY KEY, role TEXT NOT NULL, pub TEXT NOT NULL, name TEXT NOT NULL,
  addedAt INTEGER NOT NULL, lastSeen INTEGER NOT NULL);
CREATE TABLE pending (
  id TEXT PRIMARY KEY, pub TEXT NOT NULL, name TEXT NOT NULL, claimToken TEXT NOT NULL,
  proof TEXT NOT NULL, expiresAt INTEGER NOT NULL);
CREATE TABLE invites (claimToken TEXT PRIMARY KEY, expiresAt INTEGER NOT NULL, createdAt INTEGER NOT NULL);
CREATE TABLE nonces (nonce TEXT PRIMARY KEY, exp INTEGER NOT NULL);
CREATE TABLE goodbyes (id TEXT PRIMARY KEY);
CREATE TABLE push_tokens (
  deviceId TEXT PRIMARY KEY, token TEXT NOT NULL, sandbox INTEGER NOT NULL,
  armed INTEGER NOT NULL, lostNotified INTEGER NOT NULL DEFAULT 0, updatedAt INTEGER NOT NULL);
`;

interface Bucket {
  tokens: number;
  at: number;
}

export class Room extends DurableObject<Env> {
  private readonly sql: SqlStorage;
  /** null = not yet checked. */
  private existsCache: boolean | null = null;
  private lastTouch = 0;
  private iceCache: { servers: IceServer[]; exp: number } | null = null;
  /** Relay token buckets per socket (memory only: a woken object starts them full). */
  private readonly buckets = new WeakMap<WebSocket, Bucket>();
  private lastSweep = 0;
  private pushTableEnsured = false;
  /** Overridable in tests. */
  turn: TurnConfig | null;
  apns: ApnsConfig | null;
  livenessMs = LIVENESS_MS;
  sweepIntervalMs = SWEEP_INTERVAL_MS;
  iceFetch: FetchLike = (input, init) => fetch(input, init);
  apnsFetch: FetchLike = (input, init) => fetch(input, init);

  constructor(ctx: DurableObjectState, env: Env) {
    super(ctx, env);
    this.sql = ctx.storage.sql;
    this.turn = turnConfigFromEnv(env);
    this.apns = apnsConfigFromEnv(env);
    // Answered by the runtime without waking the object.
    ctx.setWebSocketAutoResponse(
      new WebSocketRequestResponsePair("ping", "pong"),
    );
  }

  // ------------------------------------------------------------ storage

  /**
   * A room exists once it has a schema. Requests for unknown rooms never write,
   * so probing random ids leaves no stored Durable Objects behind.
   */
  private exists(): boolean {
    if (this.existsCache === null) {
      this.existsCache =
        this.sql
          .exec(
            "SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = 'devices'",
          )
          .toArray().length > 0;
    }
    return this.existsCache;
  }

  private device(id: string): DeviceRow | null {
    return (
      this.sql
        .exec<DeviceRow>("SELECT * FROM devices WHERE id = ?", id)
        .toArray()[0] ?? null
    );
  }

  private devices(): DeviceRow[] {
    return this.sql
      .exec<DeviceRow>(
        "SELECT * FROM devices ORDER BY role = 'parent', addedAt, id",
      )
      .toArray();
  }

  private parentCount(): number {
    return this.sql
      .exec<{ n: number }>(
        "SELECT COUNT(*) AS n FROM devices WHERE role = 'parent'",
      )
      .one().n;
  }

  private baby(): DeviceRow | null {
    return (
      this.sql
        .exec<DeviceRow>("SELECT * FROM devices WHERE role = 'baby'")
        .toArray()[0] ?? null
    );
  }

  private pendingDevice(id: string): PendingRow | null {
    return (
      this.sql
        .exec<PendingRow>("SELECT * FROM pending WHERE id = ?", id)
        .toArray()[0] ?? null
    );
  }

  private pendingDevices(): PendingRow[] {
    return this.sql
      .exec<PendingRow>("SELECT * FROM pending ORDER BY expiresAt, id")
      .toArray();
  }

  private getMeta(k: string): string | null {
    const row = this.sql
      .exec<{ v: string }>("SELECT v FROM meta WHERE k = ?", k)
      .toArray()[0];
    return row ? row.v : null;
  }

  private setMeta(k: string, v: string): void {
    this.sql.exec(
      "INSERT INTO meta (k, v) VALUES (?, ?) ON CONFLICT (k) DO UPDATE SET v = excluded.v",
      k,
      v,
    );
  }

  private roomId(): string {
    return this.getMeta("roomId") ?? "";
  }

  /** Records activity, persisted at most daily. The GC alarm reads it when it fires. */
  private touch(now: number): void {
    if (now - this.lastTouch < TOUCH_INTERVAL_MS) return;
    const stored = Number(this.getMeta("lastActive") ?? 0);
    if (now - stored < TOUCH_INTERVAL_MS) {
      this.lastTouch = stored;
      return;
    }
    this.setMeta("lastActive", String(now));
    this.lastTouch = now;
  }

  private ensurePushTable(): void {
    if (this.pushTableEnsured) return;
    this.sql.exec(`CREATE TABLE IF NOT EXISTS push_tokens (
      deviceId TEXT PRIMARY KEY, token TEXT NOT NULL, sandbox INTEGER NOT NULL,
      armed INTEGER NOT NULL, lostNotified INTEGER NOT NULL DEFAULT 0, updatedAt INTEGER NOT NULL)`);
    this.pushTableEnsured = true;
  }

  private hasArmedPushTokens(): boolean {
    if (!this.exists()) return false;
    this.ensurePushTable();
    return (
      this.sql
        .exec("SELECT 1 FROM push_tokens WHERE armed = 1 LIMIT 1")
        .toArray().length > 0
    );
  }

  /**
   * When the room next needs the alarm: the first waiting parent's expiry, the end of a room that never had a
   * parent, 90 days after its last activity, or (when an armed push-token parent exists) the listening baby's
   * liveness deadline (`baby.aliveAt + livenessMs`).
   */
  private nextAlarm(now = Date.now()): number {
    const created = Number(this.getMeta("created") ?? 0);
    const lastActive = Number(this.getMeta("lastActive") ?? created);
    let due = lastActive + ROOM_TTL_MS;
    if (this.getMeta("paired") === null)
      due = Math.min(due, created + UNPAIRED_ROOM_TTL_MS);
    const pending = this.sql
      .exec<{ t: number | null }>("SELECT MIN(expiresAt) AS t FROM pending")
      .one().t;
    if (pending !== null) due = Math.min(due, pending);
    if (this.hasArmedPushTokens()) {
      for (const ws of this.ctx.getWebSockets()) {
        const att = this.socketIdentity(ws);
        if (
          !att ||
          att.closing ||
          !isOpen(ws) ||
          att.role !== "baby" ||
          !att.listening
        )
          continue;
        due = Math.min(
          due,
          Math.max(now + 1, this.aliveAt(ws, att) + this.livenessMs + 1),
        );
      }
    }
    return due;
  }

  /** Arms the alarm for [due] unless an earlier alarm is already set (when it fires, it re-arms for [nextAlarm]). */
  private async armAlarm(due = this.nextAlarm()): Promise<void> {
    const current = await this.ctx.storage.getAlarm();
    if (current === null || due < current) await this.ctx.storage.setAlarm(due);
  }

  private async destroy(): Promise<void> {
    const roomId = this.roomId();
    for (const ws of this.ctx.getWebSockets())
      this.closeSocket(ws, CLOSE_UNPAIRED, "unpaired", "unpaired");
    await this.ctx.storage.deleteAlarm();
    await this.ctx.storage.deleteAll();
    this.existsCache = false;
    this.pushTableEnsured = false;
    this.lastTouch = 0;
    this.iceCache = null;
    if (roomId) await this.codes().revoke(roomId);
  }

  private codes() {
    return this.env.CODES.get(this.env.CODES.idFromName("codes"));
  }

  /** Rejects a nonce seen in the last 10 minutes, then remembers it. */
  private useNonce(nonce: string, now: number): void {
    this.sql.exec("DELETE FROM nonces WHERE exp <= ?", now);
    if (
      this.sql.exec("SELECT 1 FROM nonces WHERE nonce = ?", nonce).toArray()
        .length > 0
    )
      throw new HttpError(unauthorized("nonce already used"));
    this.sql.exec(
      "INSERT INTO nonces (nonce, exp) VALUES (?, ?)",
      nonce,
      now + NONCE_TTL_MS,
    );
  }

  /**
   * Checks a request signed by a device of this room: 401 with the server time on clock skew, the one `unpaired`
   * answer for an unknown room, an unknown device or a bad signature, 401 for a reused nonce.
   */
  private async authDevice(
    signed: SignedBy,
    message: string,
    now: number,
  ): Promise<DeviceRow> {
    if (!withinSkew(signed.ts, now)) throw new HttpError(skewError(now));
    const device = this.exists() ? this.device(signed.deviceId) : null;
    if (!device || !(await verifySignature(device.pub, signed.sig, message)))
      throw new HttpError(unpaired());
    this.useNonce(signed.nonce, now);
    return device;
  }

  private async authBaby(
    signed: SignedBy,
    message: string,
    now: number,
  ): Promise<DeviceRow> {
    const device = await this.authDevice(signed, message, now);
    if (device.role !== "baby")
      throw new HttpError(forbidden("only the baby device may do this"));
    return device;
  }

  // ------------------------------------------------------------ RPC: HTTP API

  /**
   * Opens an invite (restarting it if it is open), creating the room first if it doesn't exist. Only the room's
   * baby device may open invites in an existing room.
   */
  async createRoom(input: CreateRoomInput): Promise<Result> {
    return this.guard(async () => {
      const now = Date.now();
      const { roomId, device, claimToken, ts, nonce, sig } = input;
      if (!withinSkew(ts, now)) return skewError(now);
      if (
        !(await verifySignature(
          device.pub,
          sig,
          `bm-create-v1|${roomId}|${device.id}|${ts}|${nonce}|${claimToken}`,
        ))
      ) {
        return unauthorized("bad signature");
      }
      const expiresAt = now + INVITE_TTL_MS;
      if (this.exists()) {
        const baby = this.baby();
        if (
          !baby ||
          baby.id !== device.id ||
          !timingSafeEqualStr(baby.pub, device.pub)
        ) {
          return fail(
            409,
            "conflict",
            "room exists with a different baby device",
          );
        }
        this.useNonce(nonce, now);
        this.sql.exec(
          `INSERT INTO invites (claimToken, expiresAt, createdAt) VALUES (?, ?, ?)
           ON CONFLICT (claimToken) DO UPDATE SET expiresAt = excluded.expiresAt, createdAt = excluded.createdAt`,
          claimToken,
          expiresAt,
          now,
        );
        await this.trimInvites(now);
        this.touch(now);
        return ok(201, { roomId, expiresAt });
      }
      this.ctx.storage.transactionSync(() => {
        this.sql.exec(SCHEMA);
        this.setMeta("roomId", roomId);
        this.setMeta("created", String(now));
        this.setMeta("lastActive", String(now));
        this.sql.exec(
          "INSERT INTO devices (id, role, pub, name, addedAt, lastSeen) VALUES (?, 'baby', ?, ?, ?, ?)",
          device.id,
          device.pub,
          device.name,
          now,
          now,
        );
        this.sql.exec(
          "INSERT INTO invites (claimToken, expiresAt, createdAt) VALUES (?, ?, ?)",
          claimToken,
          expiresAt,
          now,
        );
      });
      this.existsCache = true;
      this.lastTouch = now;
      this.useNonce(nonce, now);
      await this.armAlarm();
      log("room_created");
      return ok(201, { roomId, expiresAt });
    });
  }

  /**
   * Authorises a code request: the baby signed it and SHA-256("bm-claim-v1"‖secret)
   * matches an open invite. Returns the invite's claimToken and expiry so the
   * Worker can store the code in the Codes object.
   */
  async checkCodeRequest(input: CodeCheckInput): Promise<Result> {
    return this.guard(async () => {
      const now = Date.now();
      const { roomId, deviceId, secret, ts, nonce } = input;
      await this.authBaby(
        input,
        `bm-code-v1|${roomId}|${deviceId}|${ts}|${nonce}|${secret}`,
        now,
      );
      const claimToken = await claimTokenFromSecret(b64uDecode(secret, 32)!);
      const invite = this.invite(claimToken);
      if (!invite) return notFound("no open invite for this secret");
      if (invite.expiresAt <= now)
        return fail(410, "expired", "the invite has expired");
      return ok(200, { claimToken, expiresAt: invite.expiresAt });
    });
  }

  /**
   * Uses an invite to ask to become a parent. The device then waits for the baby phone's approval: it can't open
   * a socket or receive anything until then.
   */
  async join(input: JoinInput): Promise<Result> {
    return this.guard(async () => {
      const now = Date.now();
      const { roomId, claimToken, device, proof, ts, nonce, sig } = input;
      // An unknown room answers like a wrong invite.
      if (!this.exists())
        return notFound("no open invite for this claim token");
      if (!withinSkew(ts, now)) return skewError(now);
      if (
        !(await verifySignature(
          device.pub,
          sig,
          `bm-join-v1|${roomId}|${device.id}|${ts}|${nonce}|${claimToken}|${proof}`,
        ))
      ) {
        return unauthorized("bad signature");
      }
      this.useNonce(nonce, now);
      const member = this.device(device.id);
      if (member) {
        // A parent phone that lost its pairing while the room kept it scans again. Only with its own key and a live
        // invite: then it leaves the room and asks like any new phone, so the baby phone approves it and learns the
        // pair key of the invite it used. A key is never replaced, and the baby phone can't join as a parent.
        const live = this.invite(claimToken);
        if (
          member.role !== "parent" ||
          !timingSafeEqualStr(member.pub, device.pub) ||
          !live ||
          live.expiresAt <= now
        )
          return fail(409, "conflict", "this device is already in the room");
      }
      this.purgePending(now);
      const waiting = this.pendingDevice(device.id);
      if (waiting) {
        // A retry of the same join (the answer got lost): the same answer.
        if (
          timingSafeEqualStr(waiting.pub, device.pub) &&
          waiting.claimToken === claimToken
        )
          return ok(202, { pending: true, expiresAt: waiting.expiresAt });
        return fail(409, "conflict", "this device is already waiting");
      }
      const invite = this.invite(claimToken);
      if (!invite) return notFound("no open invite for this claim token");
      if (invite.expiresAt <= now) {
        this.sql.exec("DELETE FROM invites WHERE claimToken = ?", claimToken);
        return fail(410, "expired", "the invite has expired");
      }
      const waitingCount = this.pendingDevices().length;
      // A returning parent leaves the room as it starts to wait: it doesn't count twice.
      if (this.parentCount() - (member ? 1 : 0) + waitingCount >= MAX_PARENTS)
        return fail(
          409,
          "room_full",
          `a room holds at most ${MAX_PARENTS} parents`,
        );
      if (waitingCount >= MAX_PENDING)
        return fail(409, "conflict", "too many phones are waiting");
      const expiresAt = now + PENDING_TTL_MS;
      this.ctx.storage.transactionSync(() => {
        this.ensurePushTable();
        if (member) {
          this.sql.exec("DELETE FROM devices WHERE id = ?", device.id);
          this.sql.exec("DELETE FROM goodbyes WHERE id = ?", device.id);
          this.sql.exec(
            "DELETE FROM push_tokens WHERE deviceId = ?",
            device.id,
          );
        }
        this.sql.exec("DELETE FROM invites WHERE claimToken = ?", claimToken);
        this.sql.exec(
          "INSERT INTO pending (id, pub, name, claimToken, proof, expiresAt) VALUES (?, ?, ?, ?, ?, ?)",
          device.id,
          device.pub,
          device.name,
          claimToken,
          proof,
          expiresAt,
        );
      });
      if (member) {
        for (const ws of this.ctx.getWebSockets(device.id))
          this.closeSocket(ws, CLOSE_UNPAIRED, "unpaired", "unpaired");
        this.broadcastDevices();
      }
      await this.codes().revoke(roomId, [claimToken]);
      await this.armAlarm();
      this.touch(now);
      this.sendPending();
      log("parent_waiting");
      return ok(202, { pending: true, expiresAt });
    });
  }

  /** The baby phone admits a waiting parent (the one with exactly this key). */
  async approve(input: ApproveInput): Promise<Result> {
    return this.guard(async () => {
      const now = Date.now();
      const { roomId, deviceId, targetId, pub, ts, nonce } = input;
      await this.authBaby(
        input,
        `bm-approve-v1|${roomId}|${deviceId}|${ts}|${nonce}|${targetId}|${pub}`,
        now,
      );
      this.purgePending(now);
      const waiting = this.pendingDevice(targetId);
      if (!waiting) return notFound("no such device is waiting");
      if (!timingSafeEqualStr(waiting.pub, pub))
        return fail(409, "conflict", "the waiting device has another key");
      if (this.parentCount() >= MAX_PARENTS)
        return fail(
          409,
          "room_full",
          `a room holds at most ${MAX_PARENTS} parents`,
        );
      this.ctx.storage.transactionSync(() => {
        this.sql.exec("DELETE FROM pending WHERE id = ?", targetId);
        this.sql.exec(
          "INSERT INTO devices (id, role, pub, name, addedAt, lastSeen) VALUES (?, 'parent', ?, ?, ?, ?)",
          targetId,
          waiting.pub,
          waiting.name,
          now,
          now,
        );
        this.setMeta("paired", "1");
      });
      this.touch(now);
      this.broadcastDevices();
      this.sendPending();
      log("parent_approved");
      return ok(201, { devices: this.deviceList() });
    });
  }

  /**
   * The room's devices as `welcome` lists them, for a paired device that only looks: it opens no socket, so it can't
   * replace its own session's socket or appear online to the others. A device still waiting for approval learns
   * only that it waits.
   */
  async listDevices(input: ListInput): Promise<Result> {
    return this.guard(async () => {
      const now = Date.now();
      const { roomId, deviceId, ts, nonce, sig } = input;
      const message = `bm-devices-v1|${roomId}|${deviceId}|${ts}|${nonce}`;
      if (!withinSkew(ts, now)) return skewError(now);
      this.purgePending(now);
      const waiting = this.exists() ? this.pendingDevice(deviceId) : null;
      if (waiting) {
        if (!(await verifySignature(waiting.pub, sig, message)))
          return unpaired();
        this.useNonce(nonce, now);
        return ok(202, { pending: true, expiresAt: waiting.expiresAt });
      }
      await this.authDevice(input, message, now);
      this.sweep(now);
      return ok(200, { devices: this.deviceList(now), serverTime: now });
    });
  }

  /**
   * Removes a device: a device may remove itself, the baby any parent or waiting parent (that is how it denies
   * one). A waiting parent may withdraw itself.
   */
  async removeDevice(input: RemoveInput): Promise<Result> {
    return this.guard(async () => {
      const now = Date.now();
      const { roomId, deviceId, targetId, ts, nonce, sig } = input;
      const message = `bm-delete-v1|${roomId}|${deviceId}|${ts}|${nonce}|${targetId}`;
      if (!withinSkew(ts, now)) return skewError(now);
      const waitingSelf =
        this.exists() && deviceId === targetId
          ? this.pendingDevice(deviceId)
          : null;
      if (waitingSelf) {
        if (!(await verifySignature(waitingSelf.pub, sig, message)))
          return unpaired();
        this.useNonce(nonce, now);
        this.sql.exec("DELETE FROM pending WHERE id = ?", deviceId);
        this.sendPending();
        return ok(204);
      }
      const signer = await this.authDevice(input, message, now);
      if (signer.id !== targetId && signer.role !== "baby")
        return forbidden("a parent may only remove itself");
      if (this.pendingDevice(targetId)) {
        this.sql.exec("DELETE FROM pending WHERE id = ?", targetId);
        this.sendPending();
        log("parent_denied");
        return ok(204);
      }
      const target = this.device(targetId);
      if (!target) return notFound("unknown device");
      if (target.role === "baby") {
        await this.destroy();
        log("room_deleted");
        return ok(204);
      }
      this.ensurePushTable();
      this.sql.exec("DELETE FROM devices WHERE id = ?", target.id);
      this.sql.exec("DELETE FROM goodbyes WHERE id = ?", target.id);
      this.sql.exec("DELETE FROM push_tokens WHERE deviceId = ?", target.id);
      for (const ws of this.ctx.getWebSockets(target.id))
        this.closeSocket(ws, CLOSE_UNPAIRED, "unpaired", "unpaired");
      this.touch(now);
      this.broadcastDevices();
      log("parent_removed");
      return ok(204);
    });
  }

  /** Registers or updates a parent device's APNs push token for background alerts. */
  async registerPushToken(input: PushRegisterInput): Promise<Result> {
    return this.guard(async () => {
      const now = Date.now();
      const { roomId, deviceId, token, sandbox, armed, ts, nonce } = input;
      const device = await this.authDevice(
        input,
        `bm-push-v1|${roomId}|${deviceId}|${ts}|${nonce}|${token}|${sandbox ? 1 : 0}|${armed ? 1 : 0}`,
        now,
      );
      if (device.role !== "parent")
        return forbidden("only parent devices may register push tokens");
      this.ensurePushTable();
      this.sql.exec(
        `INSERT INTO push_tokens (deviceId, token, sandbox, armed, lostNotified, updatedAt)
         VALUES (?, ?, ?, ?, 0, ?)
         ON CONFLICT (deviceId) DO UPDATE SET
           token = excluded.token,
           sandbox = excluded.sandbox,
           armed = excluded.armed,
           lostNotified = 0,
           updatedAt = excluded.updatedAt`,
        deviceId,
        token,
        sandbox ? 1 : 0,
        armed ? 1 : 0,
        now,
      );
      if (armed) await this.armAlarm(this.nextAlarm(now));
      this.touch(now);
      return ok(200, { ok: true });
    });
  }

  /** Removes a parent device's APNs push token (e.g. when monitoring stops). */
  async removePushToken(input: PushDeleteInput): Promise<Result> {
    return this.guard(async () => {
      const now = Date.now();
      const { roomId, deviceId, ts, nonce } = input;
      await this.authDevice(
        input,
        `bm-push-delete-v1|${roomId}|${deviceId}|${ts}|${nonce}`,
        now,
      );
      this.ensurePushTable();
      this.sql.exec("DELETE FROM push_tokens WHERE deviceId = ?", deviceId);
      this.touch(now);
      return ok(204);
    });
  }

  private invite(claimToken: string): { expiresAt: number } | null {
    return (
      this.sql
        .exec<{ expiresAt: number }>(
          "SELECT expiresAt FROM invites WHERE claimToken = ?",
          claimToken,
        )
        .toArray()[0] ?? null
    );
  }

  /** Drops expired invites and keeps only the newest MAX_OPEN_INVITES; codes of dropped invites go too. */
  private async trimInvites(now: number): Promise<void> {
    const dropped = this.sql
      .exec<{ claimToken: string }>(
        `SELECT claimToken FROM invites WHERE expiresAt <= ? OR claimToken NOT IN
           (SELECT claimToken FROM invites ORDER BY createdAt DESC, claimToken LIMIT ?)`,
        now,
        MAX_OPEN_INVITES,
      )
      .toArray()
      .map((r) => r.claimToken);
    if (dropped.length === 0) return;
    for (const token of dropped)
      this.sql.exec("DELETE FROM invites WHERE claimToken = ?", token);
    await this.codes().revoke(this.roomId(), dropped);
  }

  /** Forgets waiting parents whose time ran out. Returns whether any went. */
  private purgePending(now: number): boolean {
    if (!this.exists()) return false;
    const before = this.pendingDevices().length;
    this.sql.exec("DELETE FROM pending WHERE expiresAt <= ?", now);
    return this.pendingDevices().length !== before;
  }

  private async guard(fn: () => Promise<Result>): Promise<Result> {
    try {
      return await fn();
    } catch (e) {
      if (e instanceof HttpError) return e.result;
      throw e;
    }
  }

  // ------------------------------------------------------------ WebSocket

  async fetch(request: Request): Promise<Response> {
    try {
      return await this.acceptSocket(request);
    } catch (e) {
      if (e instanceof HttpError) return resultResponse(e.result);
      throw e;
    }
  }

  private async acceptSocket(request: Request): Promise<Response> {
    const now = Date.now();
    const url = new URL(request.url);
    const roomId = roomIdField(
      decodeURIComponent(url.pathname.split("/")[3] ?? ""),
    );
    const q = url.searchParams;
    const deviceId = deviceIdField(q.get("device"), "device");
    const ts = tsField(q.get("ts"));
    const nonce = nonceField(q.get("nonce"));
    const sig = sigField(q.get("sig"));
    const listening = listeningField(q.get("listening"));

    if (!withinSkew(ts, now)) return resultResponse(skewError(now));
    // Room, device and signature come before the upgrade check, so a client whose WebSocket library hides the
    // refused handshake can ask with a plain GET whether it was unpaired.
    const device = this.exists() ? this.device(deviceId) : null;
    if (
      !device ||
      !(await verifySignature(
        device.pub,
        sig,
        `bm-ws-v2|${roomId}|${deviceId}|${ts}|${nonce}|${listening ? 1 : 0}`,
      ))
    )
      return resultResponse(unpaired());
    if (request.headers.get("upgrade")?.toLowerCase() !== "websocket") {
      return resultResponse(
        fail(400, "bad_request", "expected a WebSocket upgrade"),
      );
    }
    this.useNonce(nonce, now);

    const iceServers = await this.iceServers(now);
    // The room or device may have gone while we waited for TURN credentials.
    if (!this.exists() || !this.device(deviceId))
      return resultResponse(unpaired());

    // A device has one socket per room: a newer one replaces the older ones, which then say nothing more (no
    // presence, no goodbye); only the change from what the room knew to what the new socket is gets announced.
    this.sweep(now);
    const before = this.presenceOf(deviceId, now);
    const older = this.ctx.getWebSockets(deviceId);
    // Upgrades can arrive late (the phone closed one during its handshake, or gave up waiting, and connected again):
    // one signed before the live socket was is stale and must not take over. Nor may a socket outside a session (the
    // pairing screen, a one-off stop) end the device's running session, unless that session said it is leaving.
    for (const ws of older) {
      const att = this.socketIdentity(ws);
      if (!att || !this.live(ws, att, now)) continue;
      if (typeof att.ts === "number" && ts < att.ts)
        return resultResponse(
          superseded("a newer connection of this device is open"),
        );
      if (!listening && att.listening === true && att.bye !== true)
        return resultResponse(superseded("this device's session is running"));
    }
    const saidBye = older.some((ws) => {
      const att = this.socketIdentity(ws);
      return att?.listening === true && att.bye === true && !att.closing;
    });
    for (const ws of older)
      this.closeSocket(ws, CLOSE_REPLACED, "replaced", "replaced");

    const [client, server] = Object.values(new WebSocketPair()) as [
      WebSocket,
      WebSocket,
    ];
    this.ctx.acceptWebSocket(server, [device.role, deviceId]);
    server.serializeAttachment({
      id: deviceId,
      role: device.role,
      listening,
      at: now,
      ts,
    } satisfies Attachment);

    if (listening) {
      // A new session: whatever the last one said about leaving no longer holds.
      this.sql.exec("DELETE FROM goodbyes WHERE id = ?", deviceId);
      if (device.role === "baby") {
        this.ensurePushTable();
        this.sql.exec("UPDATE push_tokens SET lostNotified = 0");
      }
    } else if (before.listening) {
      // The session's socket gave way to one that doesn't listen: the session ended now.
      this.sessionEnded(deviceId, now, saidBye);
    }
    this.touch(now);

    send(server, {
      t: "welcome",
      you: deviceId,
      role: device.role,
      devices: this.deviceList(now),
      ...(device.role === "baby" ? { pending: this.pendingList(now) } : {}),
      iceServers,
      serverTime: now,
    });
    // A session that ended on purpose (`leave`) and a new one already: the others must hear of the new one, even
    // though the room's view didn't change (its goodbye reached them; its close may still be on the way).
    if (listening && saidBye)
      this.announce(deviceId, OFFLINE, { online: true, listening });
    else this.announce(deviceId, before, { online: true, listening });
    // Arm a single one-shot liveness check when a parent connects to an existing baby socket so older clients that
    // don't send `check` still discover a silently-dead baby on startup without keeping a periodic alarm all night.
    let alarmDue = this.nextAlarm();
    if (device.role === "parent") {
      for (const ws of this.ctx.getWebSockets()) {
        const att = this.socketIdentity(ws);
        if (!att || att.closing || !isOpen(ws) || att.role !== "baby") continue;
        alarmDue = Math.min(
          alarmDue,
          Math.max(now + 1, this.aliveAt(ws, att) + this.livenessMs + 1),
        );
      }
    }
    await this.armAlarm(alarmDue);
    return new Response(null, { status: 101, webSocket: client });
  }

  async webSocketMessage(
    ws: WebSocket,
    message: string | ArrayBuffer,
  ): Promise<void> {
    const size =
      typeof message === "string" ? utf8Length(message) : message.byteLength;
    if (size > MAX_WS_FRAME_BYTES) {
      this.closeSocket(ws, CLOSE_TOO_LARGE, "message too large");
      return;
    }
    if (typeof message !== "string") return;
    const sender = this.socketIdentity(ws);
    if (!sender || sender.closing) return;
    // A session sends something every few seconds: a cheap moment to notice sockets that went silent.
    const now = Date.now();
    if (now - this.lastSweep >= this.sweepIntervalMs) this.sweep(now);

    let msg: unknown;
    try {
      msg = JSON.parse(message);
    } catch {
      msg = null;
    }
    const t = isObject(msg) && typeof msg.t === "string" ? msg.t : null;
    // Over budget: closed, so the phone notices and reconnects, rather than having its messages vanish. The server's
    // `leave` and the safety messages are never limited.
    if (!(t !== null && UNLIMITED_TYPES.has(t)) && !this.takeToken(ws)) {
      this.closeSocket(ws, CLOSE_RATE_LIMITED, "rate limited", "limited");
      this.ended(ws, sender, now, now);
      log("rate_limited");
      return;
    }
    if (!isObject(msg) || t === null) return;

    // The sender must still be paired (it may have been removed meanwhile).
    if (!this.exists() || !this.device(sender.id)) {
      this.closeSocket(ws, CLOSE_UNPAIRED, "unpaired", "unpaired");
      return;
    }
    // For the server: the device is stopping on purpose (remembered when this socket closes).
    if (t === "leave") {
      if (!sender.bye) {
        try {
          ws.serializeAttachment({ ...sender, bye: true } satisfies Attachment);
        } catch {
          // socket already closed
        }
      }
      return;
    }
    // On-demand liveness sweep requested by a peer whose partner went silent.
    if (t === "check") {
      if (this.lastSweep !== now) this.sweep(now);
      return;
    }

    const senders = RELAY_SENDERS.get(t);
    if (!senders || !senders.includes(sender.role)) return;
    if (typeof msg.box !== "string") return;

    // The baby talks to one parent, a parent to the baby: each pair has its own key, so every message is addressed.
    if (typeof msg.to !== "string" || msg.to === sender.id) return;
    const target = this.device(msg.to);
    if (target && target.role === sender.role) return;
    if (!target) return;

    // Only what the phones need: the type, the addressing and the sealed box.
    if (msg.box.length > 0) {
      const out = JSON.stringify({
        t,
        from: sender.id,
        to: target.id,
        box: msg.box,
      });
      for (const peer of this.ctx.getWebSockets(target.id))
        if (isOpen(peer)) sendRaw(peer, out);
    }
    if (t === "alert" && target.role === "parent") {
      await this.sendPushIfArmed(target.id, "alert");
    }
    this.touch(Date.now());
  }

  /** A socket's relay budget: [RELAY_BURST] at once, refilled at [RELAY_PER_SECOND]. Garbage counts too. */
  private takeToken(ws: WebSocket): boolean {
    const now = Date.now();
    const b = this.buckets.get(ws) ?? { tokens: RELAY_BURST, at: now };
    b.tokens = Math.min(
      RELAY_BURST,
      b.tokens + ((now - b.at) / 1000) * RELAY_PER_SECOND,
    );
    b.at = now;
    this.buckets.set(ws, b);
    if (b.tokens < 1) return false;
    b.tokens -= 1;
    return true;
  }

  async webSocketClose(
    ws: WebSocket,
    _code: number,
    _reason: string,
    _wasClean: boolean,
  ): Promise<void> {
    this.socketGone(ws);
  }

  async webSocketError(ws: WebSocket, _error: unknown): Promise<void> {
    this.socketGone(ws);
  }

  private socketGone(ws: WebSocket): void {
    const identity = this.socketIdentity(ws);
    // Replaced, removed or found silent: the server already said what changed.
    if (!identity || identity.closing) return;
    const now = Date.now();
    const aliveAt = this.aliveAt(ws, identity);
    const endedAt = now - aliveAt > this.livenessMs ? aliveAt : now;
    this.ended(ws, identity, now, endedAt);
  }

  /**
   * [ws] of a device is gone (closed, broke, or silent since [endedAt]): what the device still has is its other live
   * sockets. A session that ended with it is remembered (when, and whether it said `leave` first), and the others
   * hear the change.
   */
  private ended(
    ws: WebSocket,
    identity: Attachment,
    now: number,
    endedAt: number,
  ): void {
    if (!this.exists() || !this.device(identity.id)) return; // removed: "devices" was sent instead
    const after = this.presenceOf(identity.id, now, ws);
    const before: Presence = {
      online: true,
      listening: after.listening || identity.listening === true,
    };
    if (identity.listening && !after.listening)
      this.sessionEnded(identity.id, endedAt, identity.bye === true);
    this.announce(identity.id, before, after);
  }

  /** The device's session ended at [at]: "off since" then, and "stopped" if it said `leave` first. */
  private sessionEnded(id: string, at: number, bye: boolean): void {
    this.sql.exec("UPDATE devices SET lastSeen = ? WHERE id = ?", at, id);
    if (bye)
      this.sql.exec(
        "INSERT INTO goodbyes (id) VALUES (?) ON CONFLICT (id) DO NOTHING",
        id,
      );
    else this.sql.exec("DELETE FROM goodbyes WHERE id = ?", id);
  }

  /** Tells the room's other devices when [id] came, went, started or stopped its session. */
  private announce(id: string, before: Presence, after: Presence): void {
    if (before.online === after.online && before.listening === after.listening)
      return;
    this.broadcast({ t: "presence", id, ...after }, id);
  }

  /** When [ws] last showed it is alive: its connect, or its last ping (answered by the runtime, even hibernated). */
  private aliveAt(ws: WebSocket, identity: Attachment): number {
    const pinged =
      this.ctx.getWebSocketAutoResponseTimestamp(ws)?.getTime() ?? 0;
    return Math.max(identity.at ?? 0, pinged);
  }

  private live(ws: WebSocket, identity: Attachment, now: number): boolean {
    return (
      isOpen(ws) &&
      !identity.closing &&
      now - this.aliveAt(ws, identity) <= this.livenessMs
    );
  }

  /** A device's presence from its live sockets (leaving out [except]). */
  private presenceOf(id: string, now: number, except?: WebSocket): Presence {
    let online = false;
    let listening = false;
    for (const ws of this.ctx.getWebSockets(id)) {
      if (ws === except) continue;
      const identity = this.socketIdentity(ws);
      if (!identity || !this.live(ws, identity, now)) continue;
      online = true;
      if (identity.listening) listening = true;
    }
    return online ? { online, listening } : OFFLINE;
  }

  /**
   * Closes sockets that stopped pinging (the phone died or lost its network; TCP may take many minutes to notice),
   * so that "online" and "listening" mean a phone that is there now.
   * Returns true if a listening baby session went stale without saying `leave` first.
   */
  private sweep(now: number): boolean {
    this.lastSweep = now;
    let babyDied = false;
    for (const ws of this.ctx.getWebSockets()) {
      if (!isOpen(ws)) continue;
      const identity = this.socketIdentity(ws);
      if (!identity || identity.closing) continue;
      const aliveAt = this.aliveAt(ws, identity);
      if (now - aliveAt <= this.livenessMs) continue;
      if (
        identity.role === "baby" &&
        identity.listening &&
        identity.bye !== true
      )
        babyDied = true;
      this.closeSocket(ws, CLOSE_STALE, "stale", "stale");
      this.ended(ws, identity, now, aliveAt);
    }
    return babyDied;
  }

  /** Identity of a socket, from its attachment or (if that is gone) its tags. */
  private socketIdentity(ws: WebSocket): Attachment | null {
    let att: Attachment | null = null;
    try {
      att = ws.deserializeAttachment() as Attachment | null;
    } catch {
      att = null;
    }
    if (att && typeof att.id === "string") return att;
    const tags = this.ctx.getTags(ws);
    const role = tags[0];
    const id = tags[1];
    return (role === "baby" || role === "parent") && id ? { id, role } : null;
  }

  private closeSocket(
    ws: WebSocket,
    code: number,
    reason: string,
    closing?: Attachment["closing"],
  ): void {
    if (closing) {
      const identity = this.socketIdentity(ws);
      if (identity) {
        try {
          ws.serializeAttachment({ ...identity, closing } satisfies Attachment);
        } catch {
          // socket already closed
        }
      }
    }
    try {
      ws.close(code, reason);
    } catch {
      // already closed
    }
  }

  /**
   * The room's devices for `welcome` and `devices`: connected (`online`) and in a running session (`listening`). One
   * that isn't listening also says when its last session ended (`lastSeen`) and, with `stopped`, that it said it was
   * leaving first: stopped on purpose rather than gone.
   */
  private deviceList(now = Date.now()): {
    id: string;
    role: Role;
    name: string;
    pairedAt: number;
    online: boolean;
    listening: boolean;
    lastSeen?: number;
    stopped?: boolean;
  }[] {
    const goodbyes = new Set(
      this.sql
        .exec<{ id: string }>("SELECT id FROM goodbyes")
        .toArray()
        .map((r) => r.id),
    );
    return this.devices().map((d) => {
      const { online, listening } = this.presenceOf(d.id, now);
      return {
        id: d.id,
        role: d.role,
        name: d.name,
        pairedAt: d.addedAt,
        online,
        listening,
        ...(listening
          ? {}
          : { lastSeen: d.lastSeen, stopped: goodbyes.has(d.id) }),
      };
    });
  }

  /** The parents waiting for approval, as the baby phone sees them. */
  private pendingList(now: number): {
    id: string;
    name: string;
    pub: string;
    proof: string;
    expiresAt: number;
  }[] {
    return this.pendingDevices()
      .filter((p) => p.expiresAt > now)
      .map((p) => ({
        id: p.id,
        name: p.name,
        pub: p.pub,
        proof: p.proof,
        expiresAt: p.expiresAt,
      }));
  }

  /** Tells the baby phone's sockets who waits for its approval now. */
  private sendPending(): void {
    const baby = this.baby();
    if (!baby) return;
    const out = JSON.stringify({
      t: "pending",
      devices: this.pendingList(Date.now()),
    });
    for (const ws of this.ctx.getWebSockets(baby.id))
      if (isOpen(ws)) sendRaw(ws, out);
  }

  private broadcast(msg: unknown, exceptDeviceId?: string): void {
    const out = JSON.stringify(msg);
    for (const ws of this.ctx.getWebSockets()) {
      if (!isOpen(ws)) continue;
      const identity = this.socketIdentity(ws);
      if (!identity || identity.closing || identity.id === exceptDeviceId)
        continue;
      sendRaw(ws, out);
    }
  }

  private broadcastDevices(): void {
    this.broadcast({ t: "devices", devices: this.deviceList() });
  }

  // ------------------------------------------------------------ ICE servers

  private async iceServers(now: number): Promise<IceServer[]> {
    if (!this.turn) return [STUN_SERVER];
    if (this.iceCache && this.iceCache.exp > now) return this.iceCache.servers;
    const stored = this.getMeta("ice");
    if (stored) {
      try {
        const parsed = JSON.parse(stored) as {
          servers: IceServer[];
          exp: number;
        };
        if (parsed.exp > now) {
          this.iceCache = parsed;
          return parsed.servers;
        }
      } catch {
        // fall through and refresh
      }
    }
    try {
      const servers = withStun(
        await fetchTurnServers(this.turn, this.iceFetch),
      );
      this.iceCache = { servers, exp: now + ICE_CACHE_MS };
      this.setMeta("ice", JSON.stringify(this.iceCache));
      return servers;
    } catch (e) {
      log("turn_failed", {
        reason: e instanceof Error ? e.message : "unknown",
      });
      // STUN only; retry soon, but not on every connect.
      this.iceCache = {
        servers: [STUN_SERVER],
        exp: now + ICE_FAILURE_RETRY_MS,
      };
      return this.iceCache.servers;
    }
  }

  // ------------------------------------------------------------ APNs push

  private async sendPushIfArmed(
    deviceId: string,
    kind: PushAlertKind,
  ): Promise<void> {
    if (!this.apns || !this.exists()) return;
    this.ensurePushTable();
    const row =
      this.sql
        .exec<PushTokenRow>(
          "SELECT * FROM push_tokens WHERE deviceId = ? AND armed = 1",
          deviceId,
        )
        .toArray()[0] ?? null;
    if (!row) return;
    await this.deliverPush(row, kind);
  }

  private async pushConnectionLostToArmedParents(): Promise<void> {
    if (!this.apns || !this.exists()) return;
    this.ensurePushTable();
    const rows = this.sql
      .exec<PushTokenRow>(
        "SELECT * FROM push_tokens WHERE armed = 1 AND lostNotified = 0",
      )
      .toArray();
    if (rows.length === 0) return;
    for (const row of rows) {
      const delivered = await this.deliverPush(row, "connection_lost");
      if (delivered) {
        this.sql.exec(
          "UPDATE push_tokens SET lostNotified = 1 WHERE deviceId = ?",
          row.deviceId,
        );
      }
    }
  }

  private async deliverPush(
    row: PushTokenRow,
    kind: PushAlertKind,
  ): Promise<boolean> {
    if (!this.apns) return false;
    try {
      const res = await sendApnsPush(
        this.apns,
        {
          token: row.token,
          sandbox: row.sandbox === 1,
          kind,
          roomId: this.roomId(),
        },
        this.apnsFetch,
      );
      if (res.invalidToken) {
        this.sql.exec(
          "DELETE FROM push_tokens WHERE deviceId = ? AND token = ?",
          row.deviceId,
          row.token,
        );
        log("apns_token_pruned", { status: res.status });
        return false;
      }
      if (!res.ok) {
        log("apns_failed", { status: res.status, kind });
        return false;
      }
      log("apns_sent", { kind });
      return true;
    } catch (e) {
      log("apns_error", {
        kind,
        reason: e instanceof Error ? e.message : "unknown",
      });
      return false;
    }
  }

  // ------------------------------------------------------------ alarm

  /**
   * Expires waiting parents, sweeps dead nurseries for armed push parents, deletes a room that never had a parent
   * after a day and any room 90 days after its last activity; otherwise re-arms itself for the next of those.
   */
  async alarm(): Promise<void> {
    if (!this.exists()) {
      await this.ctx.storage.deleteAll();
      return;
    }
    const now = Date.now();
    const babyDied = this.sweep(now);
    if (babyDied) await this.pushConnectionLostToArmedParents();
    if (this.purgePending(now)) this.sendPending();
    const created = Number(this.getMeta("created") ?? 0);
    const lastActive = Number(this.getMeta("lastActive") ?? created);
    if (now >= lastActive + ROOM_TTL_MS) {
      await this.destroy();
      log("room_expired");
    } else if (
      this.getMeta("paired") === null &&
      now >= created + UNPAIRED_ROOM_TTL_MS
    ) {
      await this.destroy();
      log("room_unused");
    } else {
      await this.ctx.storage.setAlarm(this.nextAlarm(now));
    }
  }
}

// ------------------------------------------------------------ helpers

function isOpen(ws: WebSocket): boolean {
  return ws.readyState === WebSocket.OPEN;
}

function send(ws: WebSocket, msg: unknown): void {
  sendRaw(ws, JSON.stringify(msg));
}

function sendRaw(ws: WebSocket, text: string): void {
  try {
    ws.send(text);
  } catch {
    // The peer went away; its close handler takes care of presence.
  }
}

function utf8Length(s: string): number {
  // Fast path: every UTF-16 unit is at most 3 UTF-8 bytes.
  if (s.length * 3 <= MAX_WS_FRAME_BYTES) return s.length;
  return new TextEncoder().encode(s).byteLength;
}
