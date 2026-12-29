import React from "react";
import {
  Ruler,
  Camera,
  Square,
  Box,
  History,
  HelpCircle,
  Sun,
  Moon,
  Monitor,
} from "lucide-react";
import { ThemePref } from "../hooks/useTheme";

interface HeaderProps {
  themePref: ThemePref;
  onToggleTheme: () => void;
  isARSupported: boolean | null;
  isARActive: boolean;
  onToggleAR: () => void;
  onOpenHelp: () => void;
  onOpenHistory: () => void;
  historyCount: number;
}

function themeButtonLabel(pref: ThemePref): string {
  if (pref === "dark") return "Dark";
  if (pref === "light") return "Light";
  return "System";
}

export const Header: React.FC<HeaderProps> = ({
  themePref,
  onToggleTheme,
  isARSupported,
  isARActive,
  onToggleAR,
  onOpenHelp,
  onOpenHistory,
  historyCount,
}) => {
  const ThemeIcon =
    themePref === "dark" ? Moon : themePref === "light" ? Sun : Monitor;

  return (
    <header className="app-header">
      <div className="header-brand">
        <div className="brand-logo" aria-hidden="true">
          <Ruler size={20} strokeWidth={2.2} />
        </div>
        <div className="brand-text">
          <h1 className="brand-title">AR Ruler</h1>
          <span className="brand-subtitle">
            {isARSupported
              ? "WebXR & 3D Spatial Measurement"
              : "Interactive 3D Measurement Sandbox"}
          </span>
        </div>
      </div>

      <nav className="header-actions" aria-label="Main Navigation">
        {isARSupported ? (
          <button
            type="button"
            className={`btn btn-ar ${isARActive ? "btn-ar-active" : ""}`}
            onClick={onToggleAR}
            title={
              isARActive ? "Exit WebXR AR" : "Enter WebXR Immersive AR Mode"
            }
          >
            <span aria-hidden="true">
              {isARActive ? <Square size={15} /> : <Camera size={15} />}
            </span>
            <span>{isARActive ? "Stop AR" : "Start AR"}</span>
          </button>
        ) : (
          <span
            className="sandbox-status-chip"
            title="WebXR Immersive-AR is unavailable on this browser; using interactive 3D Sandbox."
          >
            <Box size={14} aria-hidden="true" />
            <span>3D Sandbox</span>
          </span>
        )}

        <button
          type="button"
          className="btn btn-secondary btn-badge-wrapper"
          onClick={onOpenHistory}
          aria-label={`Measurement History (${historyCount} saved)`}
          title="Measurement History"
        >
          <span aria-hidden="true">
            <History size={16} />
          </span>
          <span className="btn-label-hide-xs">History</span>
          {historyCount > 0 && (
            <span className="badge-count" aria-hidden="true">
              {historyCount}
            </span>
          )}
        </button>

        <button
          type="button"
          className="btn btn-secondary btn-icon-label"
          onClick={onOpenHelp}
          aria-label="Help and Shortcuts"
          title="Help & Shortcuts (?)"
        >
          <HelpCircle size={17} aria-hidden="true" />
          <span className="sr-only">Help</span>
        </button>

        <button
          type="button"
          className="btn btn-secondary btn-theme-toggle"
          onClick={onToggleTheme}
          aria-label={`Theme: ${themeButtonLabel(themePref)}. Click to cycle theme`}
          title={`Theme: ${themeButtonLabel(themePref)}`}
        >
          <ThemeIcon size={16} aria-hidden="true" />
          <span>{themeButtonLabel(themePref)}</span>
        </button>
      </nav>
    </header>
  );
};
