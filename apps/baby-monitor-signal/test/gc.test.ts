import { runDurableObjectAlarm, runInDurableObject } from "cloudflare:test";
import { describe, expect, it } from "vitest";
import type { Room } from "../src/room";
import {
  connect,
  invite,
  listDevices,
  newPairing,
  roomStub,
  setupRoom,
} from "./helpers";

const DAY = 86_400_000;

const alarmOf = (roomId: string) =>
  runInDurableObject(roomStub(roomId), (_i: Room, s) => s.storage.getAlarm());

const tablesLeft = (roomId: string) =>
  runInDurableObject(roomStub(roomId), async (_i: Room, s) => ({
    tables: s.storage.sql
      .exec(
        "SELECT name FROM sqlite_master WHERE type = 'table' AND name NOT LIKE '_cf%'",
      )
      .toArray().length,
    alarm: await s.storage.getAlarm(),
  }));

describe("room GC alarm", () => {
  it("a room without a parent is armed for a day after creation", async () => {
    const { roomId } = await setupRoom(0);
    const alarm = await alarmOf(roomId);
    expect(alarm).not.toBeNull();
    expect(alarm!).toBeGreaterThan(Date.now() + DAY - 60_000);
    expect(alarm!).toBeLessThanOrEqual(Date.now() + DAY);
  });

  it("deletes a room that never got a parent after a day", async () => {
    const { roomId, baby } = await setupRoom(0);
    const { sock } = await connect(baby, roomId);
    const stub = roomStub(roomId);
    await runInDurableObject(stub, (_i: Room, s) => {
      s.storage.sql.exec(
        "UPDATE meta SET v = ? WHERE k = 'created'",
        String(Date.now() - DAY - 1),
      );
    });
    expect(await runDurableObjectAlarm(stub)).toBe(true);
    expect(await sock.waitClosed()).toBe(4003);
    expect(await tablesLeft(roomId)).toEqual({ tables: 0, alarm: null });
  });

  it("a paired room lives 90 days after its last activity", async () => {
    const { roomId } = await setupRoom(1);
    const stub = roomStub(roomId);
    await runInDurableObject(stub, (_i: Room, s) => {
      s.storage.sql.exec(
        "UPDATE meta SET v = ? WHERE k = 'created'",
        String(Date.now() - 2 * DAY),
      );
    });
    // The alarm still due a day after creation finds the room paired and re-arms for 90 days.
    expect(await runDurableObjectAlarm(stub)).toBe(true);
    const alarm = await alarmOf(roomId);
    expect(alarm!).toBeGreaterThan(Date.now() + 89 * DAY);
    expect(alarm!).toBeLessThanOrEqual(Date.now() + 90 * DAY);
  });

  it("re-arms instead of deleting an active room", async () => {
    const { roomId, baby } = await setupRoom(1);
    const stub = roomStub(roomId);
    const lastActive = Date.now() - 30 * DAY;
    await runInDurableObject(stub, (_i: Room, s) => {
      s.storage.sql.exec(
        "UPDATE meta SET v = ? WHERE k = 'lastActive'",
        String(lastActive),
      );
    });
    expect(await runDurableObjectAlarm(stub)).toBe(true);
    expect(await alarmOf(roomId)).toBe(lastActive + 90 * DAY);
    expect((await invite(baby, roomId, await newPairing())).status).toBe(201);
  });

  it("deletes a room idle for 90 days and closes its sockets", async () => {
    const { roomId, baby, parents } = await setupRoom(1);
    const { sock } = await connect(baby, roomId);
    const stub = roomStub(roomId);
    await runInDurableObject(stub, (_i: Room, s) => {
      s.storage.sql.exec(
        "UPDATE meta SET v = ? WHERE k = 'lastActive'",
        String(Date.now() - 91 * DAY),
      );
    });
    expect(await runDurableObjectAlarm(stub)).toBe(true);
    expect(await sock.waitClosed()).toBe(4003);
    expect((await listDevices(parents[0]!, roomId)).status).toBe(401);
    expect(await tablesLeft(roomId)).toEqual({ tables: 0, alarm: null });
  });

  it("activity persists lastActive at most daily and never moves the alarm", async () => {
    const { roomId, baby } = await setupRoom(1);
    const stub = roomStub(roomId);
    const read = () =>
      runInDurableObject(stub, async (_i: Room, s) => ({
        lastActive: Number(
          s.storage.sql
            .exec<{ v: string }>("SELECT v FROM meta WHERE k = 'lastActive'")
            .one().v,
        ),
        alarm: await s.storage.getAlarm(),
      }));
    const first = await read();
    expect((await invite(baby, roomId, await newPairing())).status).toBe(201);
    expect(await read()).toEqual(first);

    // Two hours later (simulated by ageing the stored value and the in-memory copy): still within a day.
    await runInDurableObject(stub, (i: Room, s) => {
      s.storage.sql.exec(
        "UPDATE meta SET v = ? WHERE k = 'lastActive'",
        String(first.lastActive - 2 * 3_600_000),
      );
      (i as unknown as { lastTouch: number }).lastTouch = 0;
    });
    expect((await invite(baby, roomId, await newPairing())).status).toBe(201);
    const twoHoursLater = await read();
    expect(twoHoursLater.lastActive).toBe(first.lastActive - 2 * 3_600_000);
    expect(twoHoursLater.alarm).toBe(first.alarm);

    // Two days later (simulated by ageing the stored value and the in-memory copy): persists now.
    await runInDurableObject(stub, (i: Room, s) => {
      s.storage.sql.exec(
        "UPDATE meta SET v = ? WHERE k = 'lastActive'",
        String(first.lastActive - 2 * DAY),
      );
      (i as unknown as { lastTouch: number }).lastTouch = 0;
    });
    expect((await invite(baby, roomId, await newPairing())).status).toBe(201);
    const second = await read();
    expect(second.lastActive).toBeGreaterThanOrEqual(first.lastActive);
    // The alarm stays where it was; when it fires it reads lastActive and re-arms.
    expect(second.alarm).toBe(first.alarm);
  });
});
