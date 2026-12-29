import {
  AngleUnit,
  DistanceUnit,
  MeasurementMode,
  MeasurementRecord,
  Point3D,
  evaluateMeasurement,
} from "@plainoss/core";

export const HISTORY_STORAGE_KEY = "plainoss-ar-ruler-history";
export const MAX_HISTORY_RECORDS = 100;

export interface GeometryPreset {
  id: string;
  mode: MeasurementMode;
  label: string;
  points: Point3D[];
}

export const GEOMETRY_PRESETS: Record<string, GeometryPreset> = {
  room: {
    id: "room",
    mode: "polygon",
    label: "Sample Room (4m × 3m)",
    points: [
      { x: -2, y: 0, z: -1.5 },
      { x: 2, y: 0, z: -1.5 },
      { x: 2, y: 0, z: 1.5 },
      { x: -2, y: 0, z: 1.5 },
    ],
  },
  desk: {
    id: "desk",
    mode: "distance",
    label: "Desk Edge (1.6m)",
    points: [
      { x: -0.8, y: 0, z: 0 },
      { x: 0.8, y: 0, z: 0 },
    ],
  },
  triangle: {
    id: "triangle",
    mode: "path",
    label: "Right Triangle (3-4-5m)",
    points: [
      { x: -1.5, y: 0, z: -1.5 },
      { x: 1.5, y: 0, z: -1.5 },
      { x: 1.5, y: 0, z: 2.5 },
      { x: -1.5, y: 0, z: -1.5 },
    ],
  },
  sloped: {
    id: "sloped",
    mode: "angle",
    label: "Roof Slope (3D Angle)",
    points: [
      { x: 1.5, y: 0, z: 0 },
      { x: 0, y: 0, z: 0 },
      { x: 1.2, y: 1.2, z: 0 },
    ],
  },
};

export interface CameraPreset {
  yaw: number;
  pitch: number;
  distance: number;
  target: Point3D;
}

export const CAMERA_PRESETS: Record<"iso" | "top" | "front", CameraPreset> = {
  iso: {
    yaw: Math.PI / 4,
    pitch: Math.PI / 6,
    distance: 4.5,
    target: { x: 0, y: 0, z: 0 },
  },
  top: {
    yaw: 0,
    pitch: Math.PI / 2 - 0.05,
    distance: 5.5,
    target: { x: 0, y: 0, z: 0 },
  },
  front: {
    yaw: 0,
    pitch: Math.PI / 7,
    distance: 4.5,
    target: { x: 0, y: 0, z: 0 },
  },
};

export function placePointForMode(
  mode: MeasurementMode,
  points: Point3D[],
  newPoint: Point3D,
): Point3D[] {
  const maxPoints = mode === "distance" ? 2 : mode === "angle" ? 3 : Infinity;
  if (points.length >= maxPoints) {
    return [newPoint];
  }
  return [...points, newPoint];
}

export function createMeasurementRecord(
  mode: MeasurementMode,
  points: Point3D[],
  unit: DistanceUnit,
  angleUnit: AngleUnit,
  label?: string,
): MeasurementRecord {
  const summary = evaluateMeasurement(mode, points, unit, angleUnit, null);
  return {
    id: `${Date.now()}-${Math.random().toString(36).slice(2, 7)}`,
    timestamp: Date.now(),
    mode,
    value: summary.rawValue,
    unit: (mode === "angle"
      ? angleUnit
      : mode === "polygon"
        ? summary.primaryUnit
        : unit) as MeasurementRecord["unit"],
    formatted: summary.formatted,
    points: points.map((p) => ({ ...p })),
    label: label ?? summary.label,
  };
}

export function loadHistoryFromStorage(): MeasurementRecord[] {
  if (typeof window === "undefined") return [];
  try {
    const raw = localStorage.getItem(HISTORY_STORAGE_KEY);
    if (!raw) return [];
    const parsed = JSON.parse(raw);
    if (!Array.isArray(parsed)) return [];
    return parsed.filter(
      (item): item is MeasurementRecord =>
        Boolean(item) &&
        typeof item.id === "string" &&
        typeof item.timestamp === "number" &&
        typeof item.mode === "string" &&
        typeof item.formatted === "string" &&
        Array.isArray(item.points),
    );
  } catch {
    return [];
  }
}

export function saveHistoryToStorage(records: MeasurementRecord[]): void {
  if (typeof window === "undefined") return;
  try {
    localStorage.setItem(
      HISTORY_STORAGE_KEY,
      JSON.stringify(records.slice(0, MAX_HISTORY_RECORDS)),
    );
  } catch {
    // Ignore quota or private-mode errors
  }
}

export function formatRecordClipboardText(record: MeasurementRecord): string {
  const dateStr = new Date(record.timestamp).toLocaleString();
  return `[${record.mode.toUpperCase()}] ${record.formatted} (${record.points.length} pts — ${dateStr})`;
}
