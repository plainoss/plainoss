import React, { useRef, useEffect } from "react";
import {
  Ruler,
  Spline,
  Hexagon,
  Compass,
  Magnet,
  Undo2,
  Trash2,
} from "lucide-react";
import { MeasurementMode, DistanceUnit, AngleUnit } from "@plainoss/core";

interface ToolbarProps {
  mode: MeasurementMode;
  onSelectMode: (mode: MeasurementMode) => void;
  unit: DistanceUnit;
  onSelectUnit: (unit: DistanceUnit) => void;
  angleUnit: AngleUnit;
  onSelectAngleUnit: (unit: AngleUnit) => void;
  pointCount: number;
  onUndo: () => void;
  onClear: () => void;
  snapToGrid: boolean;
  onToggleSnap: () => void;
  onLoadPreset: (presetName: string) => void;
}

const MODES: {
  id: MeasurementMode;
  label: string;
  shortcut: string;
  icon: React.ComponentType<{ size?: number; className?: string }>;
}[] = [
  { id: "distance", label: "Distance", shortcut: "1", icon: Ruler },
  { id: "path", label: "Path", shortcut: "2", icon: Spline },
  { id: "polygon", label: "Area", shortcut: "3", icon: Hexagon },
  { id: "angle", label: "Angle", shortcut: "4", icon: Compass },
];

const UNITS: DistanceUnit[] = ["m", "cm", "mm", "in", "ft", "yd"];

export const Toolbar: React.FC<ToolbarProps> = ({
  mode,
  onSelectMode,
  unit,
  onSelectUnit,
  angleUnit,
  onSelectAngleUnit,
  pointCount,
  onUndo,
  onClear,
  snapToGrid,
  onToggleSnap,
  onLoadPreset,
}) => {
  const toolbarRef = useRef<HTMLDivElement | null>(null);

  // Fallback arrow-key roving focus when native focusgroup is unsupported
  useEffect(() => {
    const bar = toolbarRef.current;
    if (!bar) return;
    if ("focusGroup" in HTMLElement.prototype) return;

    const getItems = () =>
      Array.from(
        bar.querySelectorAll<HTMLElement>("button:not(:disabled), select"),
      );

    const onKeyDown = (e: KeyboardEvent) => {
      if (
        e.key !== "ArrowRight" &&
        e.key !== "ArrowLeft" &&
        e.key !== "Home" &&
        e.key !== "End"
      ) {
        return;
      }
      const items = getItems();
      const idx = items.indexOf(document.activeElement as HTMLElement);
      if (idx === -1) return;
      e.preventDefault();
      if (e.key === "Home") {
        items[0]?.focus();
        return;
      }
      if (e.key === "End") {
        items[items.length - 1]?.focus();
        return;
      }
      const delta = e.key === "ArrowRight" ? 1 : -1;
      const nextIdx = (idx + delta + items.length) % items.length;
      items[nextIdx]?.focus();
    };

    bar.addEventListener("keydown", onKeyDown);
    return () => bar.removeEventListener("keydown", onKeyDown);
  }, []);

  return (
    <div
      ref={toolbarRef}
      className="toolbar-container"
      role="toolbar"
      aria-label="Measurement Controls"
      aria-controls="sandbox-canvas"
      {...({ focusgroup: "toolbar wrap" } as Record<string, string>)}
    >
      {/* Mode Selectors */}
      <div
        className="segmented-group"
        role="group"
        aria-label="Measurement Mode"
      >
        {MODES.map((m) => {
          const IconComp = m.icon;
          const isSelected = mode === m.id;
          return (
            <button
              key={m.id}
              type="button"
              aria-pressed={isSelected}
              className={`btn-segment ${isSelected ? "active" : ""}`}
              onClick={() => onSelectMode(m.id)}
              title={`${m.label} Mode (${m.shortcut})`}
            >
              <span aria-hidden="true">
                <IconComp size={15} />
              </span>
              <span className="segment-label">{m.label}</span>
            </button>
          );
        })}
      </div>

      <span
        className="toolbar-divider"
        role="separator"
        aria-orientation="vertical"
      />

      {/* Distance Unit Selectors */}
      <div className="segmented-group" role="group" aria-label="Distance Unit">
        {UNITS.map((u) => {
          const isSelected = unit === u;
          return (
            <button
              key={u}
              type="button"
              aria-pressed={isSelected}
              className={`btn-segment btn-unit ${isSelected ? "active" : ""}`}
              onClick={() => onSelectUnit(u)}
              title={`Display measurements in ${u}`}
            >
              {u}
            </button>
          );
        })}
      </div>

      {/* Angle Unit Toggle when in Angle Mode */}
      {mode === "angle" && (
        <>
          <span
            className="toolbar-divider"
            role="separator"
            aria-orientation="vertical"
          />
          <div className="segmented-group" role="group" aria-label="Angle Unit">
            {(["deg", "rad"] as AngleUnit[]).map((au) => (
              <button
                key={au}
                type="button"
                aria-pressed={angleUnit === au}
                className={`btn-segment btn-unit ${angleUnit === au ? "active" : ""}`}
                onClick={() => onSelectAngleUnit(au)}
                title={`Angle unit: ${au === "deg" ? "Degrees" : "Radians"}`}
              >
                {au === "deg" ? "deg" : "rad"}
              </button>
            ))}
          </div>
        </>
      )}

      <span
        className="toolbar-divider"
        role="separator"
        aria-orientation="vertical"
      />

      {/* Action buttons */}
      <div className="toolbar-actions" role="group" aria-label="Canvas Actions">
        <button
          type="button"
          className={`btn btn-secondary btn-icon-text ${snapToGrid ? "btn-active-toggle" : ""}`}
          onClick={onToggleSnap}
          title="Snap to nearest 0.5m grid intersection (S)"
          aria-pressed={snapToGrid}
        >
          <span aria-hidden="true">
            <Magnet size={15} />
          </span>
          <span className="btn-label">Snap</span>
        </button>

        <button
          type="button"
          className="btn btn-secondary btn-icon-text"
          onClick={onUndo}
          disabled={pointCount === 0}
          title="Undo last point (Z)"
        >
          <span aria-hidden="true">
            <Undo2 size={15} />
          </span>
          <span className="btn-label">Undo</span>
        </button>

        <button
          type="button"
          className="btn btn-danger btn-icon-text"
          onClick={onClear}
          disabled={pointCount === 0}
          title="Clear all points (C / Esc)"
        >
          <span aria-hidden="true">
            <Trash2 size={15} />
          </span>
          <span className="btn-label">Clear</span>
        </button>

        {/* Presets dropdown */}
        <select
          className="preset-select"
          defaultValue=""
          onChange={(e) => {
            if (e.target.value) {
              onLoadPreset(e.target.value);
              e.target.value = "";
            }
          }}
          aria-label="Load Geometry Preset"
        >
          <option value="">Presets...</option>
          <option value="room">Sample Room (4m × 3m)</option>
          <option value="desk">Desk Edge (1.6m)</option>
          <option value="triangle">Right Triangle (3-4-5m)</option>
          <option value="sloped">Roof Slope (3D Angle)</option>
        </select>
      </div>
    </div>
  );
};
