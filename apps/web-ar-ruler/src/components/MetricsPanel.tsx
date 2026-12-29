import React from "react";
import { Copy, BookmarkCheck } from "lucide-react";
import {
  Point3D,
  MeasurementMode,
  DistanceUnit,
  AngleUnit,
  evaluateMeasurement,
  formatDistance,
} from "@plainoss/core";

interface MetricsPanelProps {
  points: Point3D[];
  hoverPoint: Point3D | null;
  mode: MeasurementMode;
  unit: DistanceUnit;
  angleUnit: AngleUnit;
  onCopy: (text: string, label: string) => void;
  onSave: () => void;
}

export const MetricsPanel: React.FC<MetricsPanelProps> = ({
  points,
  hoverPoint,
  mode,
  unit,
  angleUnit,
  onCopy,
  onSave,
}) => {
  const summary = evaluateMeasurement(
    mode,
    points,
    unit,
    angleUnit,
    hoverPoint,
  );

  return (
    <section className="metrics-card" aria-label="Live Measurement Readout">
      <div className="metrics-header">
        <span className="metrics-mode-pill">{summary.label}</span>
        <span className="points-counter">
          {points.length} point{points.length === 1 ? "" : "s"} placed
        </span>
      </div>

      <div className="metrics-primary-display">
        <div className="metrics-number-wrapper" aria-live="polite">
          <span className="metrics-big-number" data-testid="metrics-value">
            {summary.primaryValue}
          </span>
          <span className="metrics-unit-symbol" data-testid="metrics-unit">
            {summary.primaryUnit}
          </span>
        </div>

        <div className="metrics-actions">
          <button
            type="button"
            className="btn btn-secondary btn-sm"
            onClick={() => onCopy(summary.copyableFormatted, summary.label)}
            disabled={points.length === 0}
            title="Copy value to clipboard"
          >
            <Copy size={14} aria-hidden="true" />
            <span>Copy</span>
          </button>
          <button
            type="button"
            className="btn btn-primary btn-sm"
            onClick={onSave}
            disabled={!summary.isComplete}
            title="Save to Measurement History"
          >
            <BookmarkCheck size={14} aria-hidden="true" />
            <span>Save</span>
          </button>
        </div>
      </div>

      {/* Sub-breakdown details */}
      <div className="metrics-sub-details">
        {summary.perimeterMeters !== null && (
          <div className="sub-metric-row">
            <span className="sub-metric-label">Perimeter</span>
            <span className="sub-metric-value">
              {formatDistance(summary.perimeterMeters, unit)}
            </span>
          </div>
        )}

        {summary.boundingBox && (
          <div className="sub-metric-row">
            <span className="sub-metric-label">Bounds (XYZ)</span>
            <span className="sub-metric-value">
              {formatDistance(summary.boundingBox.dimensions.x, unit, 1)} ×{" "}
              {formatDistance(summary.boundingBox.dimensions.y, unit, 1)} ×{" "}
              {formatDistance(summary.boundingBox.dimensions.z, unit, 1)}
            </span>
          </div>
        )}

        {(mode === "path" || mode === "polygon") &&
          summary.segmentDistancesMeters.length > 1 && (
            <div className="sub-metric-row">
              <span className="sub-metric-label">Segments</span>
              <span className="sub-metric-value">
                {summary.segmentDistancesMeters.length} (
                {summary.segmentDistancesMeters
                  .slice(0, 3)
                  .map((d) => formatDistance(d, unit, 1))
                  .join(", ")}
                {summary.segmentDistancesMeters.length > 3 ? "…" : ""})
              </span>
            </div>
          )}

        {points.length === 0 && (
          <p className="metrics-empty-hint">
            Click on the 3D grid to place{" "}
            {mode === "angle"
              ? "3 points (arm, vertex, arm)"
              : mode === "polygon"
                ? "3+ polygon corners"
                : mode === "path"
                  ? "2+ path points"
                  : "2 endpoints"}
            .
          </p>
        )}
      </div>
    </section>
  );
};
