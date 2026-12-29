import { afterEach, describe, expect, it, vi } from "vitest";
import {
  GEOMETRY_PRESETS,
  HISTORY_STORAGE_KEY,
  createMeasurementRecord,
  formatRecordClipboardText,
  loadHistoryFromStorage,
  placePointForMode,
  saveHistoryToStorage,
} from "../src/sandbox-state";
import type { DistanceUnit, Point3D } from "@plainoss/core";

afterEach(() => {
  vi.unstubAllGlobals();
});

describe("web-ar-ruler sandbox state & persistence", () => {
  it("enforces mode-specific point placement rules across all 4 modes", () => {
    const p1: Point3D = { x: 0, y: 0, z: 0 };
    const p2: Point3D = { x: 1, y: 0, z: 0 };
    const p3: Point3D = { x: 1, y: 0, z: 1 };
    const p4: Point3D = { x: 0, y: 0, z: 1 };

    // Distance caps at 2 then restarts
    expect(placePointForMode("distance", [], p1)).toEqual([p1]);
    expect(placePointForMode("distance", [p1], p2)).toEqual([p1, p2]);
    expect(placePointForMode("distance", [p1, p2], p3)).toEqual([p3]);

    // Angle caps at 3 then restarts
    expect(placePointForMode("angle", [p1, p2], p3)).toEqual([p1, p2, p3]);
    expect(placePointForMode("angle", [p1, p2, p3], p4)).toEqual([p4]);

    // Path & polygon append indefinitely
    expect(placePointForMode("path", [p1, p2, p3], p4)).toEqual([
      p1,
      p2,
      p3,
      p4,
    ]);
    expect(placePointForMode("polygon", [p1, p2, p3], p4)).toEqual([
      p1,
      p2,
      p3,
      p4,
    ]);
  });

  it("creates measurement records across all 6 distance units and both angle units", () => {
    const units: DistanceUnit[] = ["m", "cm", "mm", "in", "ft", "yd"];
    const pts = GEOMETRY_PRESETS.desk!.points;
    for (const unit of units) {
      const rec = createMeasurementRecord("distance", pts, unit, "deg");
      expect(rec.mode).toBe("distance");
      expect(rec.unit).toBe(unit);
      expect(rec.formatted.endsWith(` ${unit}`)).toBe(true);
    }

    const room = GEOMETRY_PRESETS.room!;
    const areaRec = createMeasurementRecord(
      room.mode,
      room.points,
      "m",
      "deg",
      room.label,
    );
    expect(areaRec.formatted).toBe("12 m²");
    expect(areaRec.unit).toBe("m²");
    expect(areaRec.label).toBe(room.label);

    const slope = GEOMETRY_PRESETS.sloped!;
    const angleDeg = createMeasurementRecord(
      slope.mode,
      slope.points,
      "m",
      "deg",
    );
    expect(angleDeg.formatted).toBe("45°");
    const angleRad = createMeasurementRecord(
      slope.mode,
      slope.points,
      "m",
      "rad",
    );
    expect(angleRad.formatted).toContain("rad");
  });

  it("persists and recovers measurement history safely from localStorage", () => {
    const store = new Map<string, string>();
    vi.stubGlobal("window", {});
    vi.stubGlobal("localStorage", {
      getItem: (k: string) => store.get(k) ?? null,
      setItem: (k: string, v: string) => store.set(k, v),
    });

    const record = createMeasurementRecord(
      "polygon",
      GEOMETRY_PRESETS.room!.points,
      "m",
      "deg",
      "Sample Room",
    );
    saveHistoryToStorage([record]);
    expect(loadHistoryFromStorage()).toHaveLength(1);
    expect(formatRecordClipboardText(record)).toContain("[POLYGON] 12 m²");

    // Corrupt JSON does not throw
    store.set(HISTORY_STORAGE_KEY, "{not-valid-json");
    expect(loadHistoryFromStorage()).toEqual([]);
  });
});
