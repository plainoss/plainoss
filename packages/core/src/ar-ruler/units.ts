/**
 * AR Ruler Units & Formatting Engine
 * Unit conversions and display formatting for lengths, areas, and angles.
 */

import {
  angleBetween3D,
  boundingBox3D,
  distance3D,
  MeasurementSummary,
  pathLength3D,
  perimeter3D,
  polygonArea3D,
} from "./geometry";
import {
  AngleUnit,
  AreaUnit,
  DistanceUnit,
  MeasurementMode,
  Point3D,
} from "./types";

// Conversion factors to base SI meters
export const METERS_PER_UNIT: Record<DistanceUnit, number> = {
  mm: 0.001,
  cm: 0.01,
  m: 1.0,
  in: 0.0254,
  ft: 0.3048,
  yd: 0.9144,
};

export const AREA_UNIT_SYMBOLS: Record<DistanceUnit, AreaUnit> = {
  mm: "mm²",
  cm: "cm²",
  m: "m²",
  in: "in²",
  ft: "ft²",
  yd: "yd²",
};

/**
 * Converts a distance from one unit to another.
 */
export function convertDistance(
  value: number,
  fromUnit: DistanceUnit,
  toUnit: DistanceUnit,
): number {
  if (fromUnit === toUnit) {
    return value;
  }
  const inMeters = value * METERS_PER_UNIT[fromUnit];
  return inMeters / METERS_PER_UNIT[toUnit];
}

/**
 * Converts an area from square meters to the target unit's square representation.
 */
export function convertAreaFromMeters(
  areaInSquareMeters: number,
  toDistanceUnit: DistanceUnit,
): number {
  const factor = METERS_PER_UNIT[toDistanceUnit];
  return areaInSquareMeters / (factor * factor);
}

/**
 * Converts an area between two distance units.
 */
export function convertArea(
  value: number,
  fromDistanceUnit: DistanceUnit,
  toDistanceUnit: DistanceUnit,
): number {
  if (fromDistanceUnit === toDistanceUnit) {
    return value;
  }
  const fromFactor = METERS_PER_UNIT[fromDistanceUnit];
  const toFactor = METERS_PER_UNIT[toDistanceUnit];
  const inSquareMeters = value * (fromFactor * fromFactor);
  return inSquareMeters / (toFactor * toFactor);
}

/**
 * Converts an angle between degrees and radians.
 */
export function convertAngle(
  value: number,
  from: AngleUnit,
  to: AngleUnit,
): number {
  if (from === to) {
    return value;
  }
  if (from === "deg" && to === "rad") {
    return (value * Math.PI) / 180;
  }
  return (value * 180) / Math.PI;
}

/**
 * Formats a distance (given in meters) to a human-readable string.
 */
export function formatDistance(
  valueInMeters: number,
  targetUnit: DistanceUnit,
  decimals: number = 2,
): string {
  const converted = convertDistance(valueInMeters, "m", targetUnit);
  const rounded = Number(converted.toFixed(decimals));
  return `${rounded} ${targetUnit}`;
}

/**
 * Formats an area (given in square meters) to a human-readable string.
 */
export function formatArea(
  areaInSquareMeters: number,
  targetUnit: DistanceUnit,
  decimals: number = 2,
): string {
  const converted = convertAreaFromMeters(areaInSquareMeters, targetUnit);
  const rounded = Number(converted.toFixed(decimals));
  const symbol = AREA_UNIT_SYMBOLS[targetUnit] || `${targetUnit}²`;
  return `${rounded} ${symbol}`;
}

/**
 * Formats an angle to a human-readable string.
 */
export function formatAngle(
  angleInDegrees: number,
  unit: AngleUnit = "deg",
  decimals: number = 1,
): string {
  if (unit === "rad") {
    const rad = convertAngle(angleInDegrees, "deg", "rad");
    return `${Number(rad.toFixed(decimals + 1))} rad`;
  }
  return `${Number(angleInDegrees.toFixed(decimals))}°`;
}

/**
 * Computes complete measurement metrics and formatted output for any measurement mode.
 */
export function evaluateMeasurement(
  mode: MeasurementMode,
  points: Point3D[],
  unit: DistanceUnit,
  angleUnit: AngleUnit = "deg",
  hoverPoint: Point3D | null = null,
): MeasurementSummary {
  const activePoints = [...points];
  if (hoverPoint && points.length > 0) {
    if (
      (mode === "distance" && points.length < 2) ||
      (mode === "angle" && points.length < 3) ||
      mode === "path" ||
      mode === "polygon"
    ) {
      activePoints.push(hoverPoint);
    }
  }

  const segmentDistancesMeters: number[] = [];
  for (let i = 0; i < points.length - 1; i++) {
    const a = points[i];
    const b = points[i + 1];
    if (a && b) {
      segmentDistancesMeters.push(distance3D(a, b));
    }
  }
  if (mode === "polygon" && points.length >= 3) {
    const first = points[0];
    const last = points[points.length - 1];
    if (first && last) {
      segmentDistancesMeters.push(distance3D(last, first));
    }
  }

  const bbox = points.length > 0 ? boundingBox3D(points) : null;

  if (mode === "distance") {
    const p0 = activePoints[0];
    const p1 = activePoints[1];
    const raw = p0 && p1 ? distance3D(p0, p1) : 0;
    const formatted = formatDistance(raw, unit, 2);
    const [val = "0", u = unit] = formatted.split(" ");
    return {
      mode,
      primaryValue: val,
      primaryUnit: u,
      rawValue: raw,
      formatted,
      copyableFormatted: formatDistance(raw, unit, 3),
      label: "Linear Distance",
      isComplete: points.length >= 2,
      minimumPoints: 2,
      perimeterMeters: null,
      boundingBox: bbox,
      segmentDistancesMeters,
    };
  }

  if (mode === "path") {
    const raw = pathLength3D(activePoints);
    const formatted = formatDistance(raw, unit, 2);
    const [val = "0", u = unit] = formatted.split(" ");
    return {
      mode,
      primaryValue: val,
      primaryUnit: u,
      rawValue: raw,
      formatted,
      copyableFormatted: formatDistance(raw, unit, 3),
      label: "Continuous Path",
      isComplete: points.length >= 2,
      minimumPoints: 2,
      perimeterMeters: null,
      boundingBox: bbox,
      segmentDistancesMeters,
    };
  }

  if (mode === "polygon") {
    const raw = polygonArea3D(activePoints);
    const formatted = formatArea(raw, unit, 2);
    const areaUnit = AREA_UNIT_SYMBOLS[unit] || `${unit}²`;
    const [val = "0"] = formatted.split(" ");
    return {
      mode,
      primaryValue: val,
      primaryUnit: areaUnit,
      rawValue: raw,
      formatted,
      copyableFormatted: formatArea(raw, unit, 3),
      label: "Surface Area",
      isComplete: points.length >= 3,
      minimumPoints: 3,
      perimeterMeters: points.length >= 3 ? perimeter3D(points) : null,
      boundingBox: bbox,
      segmentDistancesMeters,
    };
  }

  // angle mode
  const p0 = activePoints[0];
  const p1 = activePoints[1];
  const p2 = activePoints[2];
  const rawDeg = p0 && p1 && p2 ? angleBetween3D(p0, p1, p2, "deg") : 0;
  const raw = angleUnit === "rad" ? convertAngle(rawDeg, "deg", "rad") : rawDeg;
  const formatted = formatAngle(rawDeg, angleUnit, 1);
  const primaryUnit = angleUnit === "deg" ? "°" : "rad";
  const primaryValue = formatted.replace("°", "").replace(" rad", "");

  return {
    mode,
    primaryValue,
    primaryUnit,
    rawValue: raw,
    formatted,
    copyableFormatted: formatAngle(rawDeg, angleUnit, 2),
    label: "Angle at Vertex P2",
    isComplete: points.length >= 3,
    minimumPoints: 3,
    perimeterMeters: null,
    boundingBox: bbox,
    segmentDistancesMeters,
  };
}
