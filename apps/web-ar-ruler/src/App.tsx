import { useState, useEffect, useRef, useCallback } from "react";
import {
  Scan,
  Crosshair,
  Move,
  Hand,
  CheckCircle2,
  RotateCcw,
  Camera,
  Ruler,
  X,
  ChevronDown,
  ExternalLink,
  Copy,
  Check,
  AlertTriangle,
} from "lucide-react";
import {
  Point3D,
  DistanceUnit,
  distance3D,
  formatDistance,
} from "@plainoss/core";
import { WebXREngine } from "./xr/webxr-engine";
import { ToastContainer, ToastAction, ToastMessage } from "./components/Toast";
import "./index.css";

const PLAY_STORE_URL =
  "https://play.google.com/store/apps/details?id=app.plainoss.arruler";

function legacyCopyText(text: string): boolean {
  const previousFocus = document.activeElement as HTMLElement | null;
  const field = document.createElement("textarea");
  field.value = text;
  field.setAttribute("readonly", "");
  field.style.cssText = "position:fixed;inset-block-start:0;opacity:0";
  document.body.append(field);
  field.select();
  try {
    return document.execCommand("copy");
  } catch {
    return false;
  } finally {
    field.remove();
    previousFocus?.focus?.({ preventScroll: true });
  }
}

function formatARError(err: unknown): string {
  if (err && typeof err === "object" && "name" in err) {
    const name = String((err as { name?: unknown }).name);
    if (name === "SecurityError") {
      return "Camera or WebXR access is blocked by browser security settings.";
    }
    if (name === "NotAllowedError") {
      return "Camera permission was denied. Allow camera access to measure.";
    }
    if (name === "NotSupportedError") {
      return "Immersive AR is unavailable on this device.";
    }
  }
  if (err instanceof Error && err.message) {
    return err.message;
  }
  return "Could not start the AR session.";
}

export function App() {
  const [unit, setUnit] = useState<DistanceUnit>("m");
  const [isARSupported, setIsARSupported] = useState<boolean | null>(null);
  const [isARActive, setIsARActive] = useState<boolean>(false);
  const [isScanning, setIsScanning] = useState<boolean>(true);
  const [arError, setArError] = useState<string | null>(null);
  const [copyStatus, setCopyStatus] = useState<"idle" | "copied" | "failed">(
    "idle",
  );
  const [draggedHandleIndex, setDraggedHandleIndex] = useState<number | null>(
    null,
  );
  const [hoveredHandleIndex, setHoveredHandleIndex] = useState<number | null>(
    null,
  );
  const [points, setPoints] = useState<Point3D[]>([]);
  const [toasts, setToasts] = useState<ToastMessage[]>([]);

  const xrCanvasRef = useRef<HTMLCanvasElement | null>(null);
  const xrEngineRef = useRef<WebXREngine | null>(null);
  const toastTimersRef = useRef<Map<string, number>>(new Map());
  const copyTimerRef = useRef<number | null>(null);

  const dismissToast = useCallback((id: string) => {
    const timer = toastTimersRef.current.get(id);
    if (timer !== undefined) {
      window.clearTimeout(timer);
      toastTimersRef.current.delete(id);
    }
    setToasts((prev) => prev.filter((t) => t.id !== id));
  }, []);

  const showToast = useCallback(
    (
      text: string,
      type: "info" | "success" | "warning" = "info",
      options?: { durationMs?: number; action?: ToastAction; id?: string },
    ) => {
      const id =
        options?.id ??
        Date.now().toString() + Math.random().toString(36).slice(2, 5);
      const durationMs = options?.durationMs ?? 2500;

      const existingTimer = toastTimersRef.current.get(id);
      if (existingTimer !== undefined) {
        window.clearTimeout(existingTimer);
      }

      setToasts((prev) => [
        ...prev.filter((t) => t.id !== id),
        { id, text, type, action: options?.action },
      ]);

      const timer = window.setTimeout(() => {
        toastTimersRef.current.delete(id);
        setToasts((prev) => prev.filter((t) => t.id !== id));
      }, durationMs);
      toastTimersRef.current.set(id, timer);
      return id;
    },
    [],
  );

  useEffect(() => {
    const timers = toastTimersRef.current;
    return () => {
      timers.forEach((timer) => window.clearTimeout(timer));
      timers.clear();
      if (copyTimerRef.current !== null) {
        window.clearTimeout(copyTimerRef.current);
      }
    };
  }, []);

  // Sync <meta name="theme-color"> with active AR HUD vs system color scheme
  useEffect(() => {
    const updateThemeColor = () => {
      const darkPreferred = window.matchMedia?.(
        "(prefers-color-scheme: dark)",
      ).matches;
      const color = isARActive
        ? "#090d18"
        : darkPreferred
          ? "#0c0e10"
          : "#f6f6f3";
      let meta = document.querySelector<HTMLMetaElement>(
        'meta[name="theme-color"]',
      );
      if (!meta) {
        meta = document.createElement("meta");
        meta.name = "theme-color";
        document.head.appendChild(meta);
      }
      meta.content = color;
    };

    updateThemeColor();
    const mq = window.matchMedia?.("(prefers-color-scheme: dark)");
    mq?.addEventListener?.("change", updateThemeColor);
    return () => mq?.removeEventListener?.("change", updateThemeColor);
  }, [isARActive]);

  // Suppress XR tap when interacting with DOM UI controls
  const handleUIControlInteraction = useCallback((e?: React.SyntheticEvent) => {
    if (e) {
      e.stopPropagation();
    }
    if (xrEngineRef.current) {
      xrEngineRef.current.suppressTap(450);
    }
  }, []);

  // Block beforexrselect on DOM overlay controls
  useEffect(() => {
    const handleBeforeXRSelect = (e: Event) => {
      const target = e.target as HTMLElement | null;
      if (
        target?.closest?.(
          ".ar-top-bar, .ar-bottom-bar, .ar-unit-select, .toast-container, button, select",
        )
      ) {
        e.preventDefault();
        xrEngineRef.current?.suppressTap(450);
      }
    };
    document.addEventListener("beforexrselect", handleBeforeXRSelect);
    return () =>
      document.removeEventListener("beforexrselect", handleBeforeXRSelect);
  }, []);

  const unitRef = useRef<DistanceUnit>(unit);
  useEffect(() => {
    unitRef.current = unit;
    if (xrEngineRef.current) {
      xrEngineRef.current.setUnit(unit);
    }
  }, [unit]);

  const initEngine = useCallback(
    (canvas: HTMLCanvasElement) => {
      if (xrEngineRef.current) return xrEngineRef.current;
      const engine = new WebXREngine(canvas, {
        onPointPlaced: (_p, currentPts) => {
          dismissToast("clear-undo");
          setPoints(currentPts);
          if (currentPts.length === 1) {
            showToast("Point 1 set. Tap end point", "info");
          } else if (
            currentPts.length === 2 &&
            currentPts[0] &&
            currentPts[1]
          ) {
            const d = distance3D(currentPts[0], currentPts[1]);
            showToast(
              `Distance: ${formatDistance(d, unitRef.current, 2)}`,
              "success",
            );
          }
        },
        onScanningStateChange: (scanning) => {
          setIsScanning(scanning);
        },
        onHandleHoverChange: (hoverIdx) => {
          setHoveredHandleIndex(hoverIdx);
        },
        onHandleGrabbed: (grabIdx, currentPts) => {
          dismissToast("clear-undo");
          setDraggedHandleIndex(grabIdx);
          setPoints([...currentPts]);
          showToast(`Moving point ${grabIdx + 1}. Tap to lock`, "info");
        },
        onHandleMoved: (_idx, currentPts) => {
          setPoints([...currentPts]);
        },
        onHandleDropped: (_dropIdx, currentPts) => {
          setDraggedHandleIndex(null);
          setPoints([...currentPts]);
          if (currentPts.length >= 2 && currentPts[0] && currentPts[1]) {
            const d = distance3D(currentPts[0], currentPts[1]);
            showToast(
              `Updated: ${formatDistance(d, unitRef.current, 2)}`,
              "success",
            );
          }
        },
        onSessionStarted: () => {
          dismissToast("ar-error");
          setArError(null);
          setIsARActive(true);
          setIsScanning(true);
          setDraggedHandleIndex(null);
          setHoveredHandleIndex(null);
          setPoints([]);
        },
        onSessionEnded: () => {
          setIsARActive(false);
          setIsScanning(true);
          setDraggedHandleIndex(null);
          setHoveredHandleIndex(null);
        },
      });
      engine.setUnit(unitRef.current);
      xrEngineRef.current = engine;
      return engine;
    },
    [dismissToast, showToast],
  );

  // Start AR session strictly from explicit user action
  const handleStartAR = useCallback(async () => {
    setArError(null);
    try {
      if (!xrCanvasRef.current) return;
      const engine = initEngine(xrCanvasRef.current);
      const rootOverlay = document.getElementById("root") || document.body;
      await engine.startAR(rootOverlay as HTMLElement);
    } catch (err: unknown) {
      const msg = formatARError(err);
      setArError(msg);
      showToast(msg, "warning", { id: "ar-error", durationMs: 5000 });
    }
  }, [initEngine, showToast]);

  // Check WebXR support on mount without auto-launching AR
  useEffect(() => {
    let active = true;
    WebXREngine.isSupported().then((supported) => {
      if (!active) return;
      setIsARSupported(supported);
      if (supported && xrCanvasRef.current) {
        initEngine(xrCanvasRef.current);
      }
    });
    return () => {
      active = false;
    };
  }, [initEngine]);

  // Clear measurement with 6 s Undo snackbar
  const handleReset = useCallback(
    (e?: React.SyntheticEvent) => {
      handleUIControlInteraction(e);
      const previousPoints = points.map((p) => ({ ...p }));
      if (xrEngineRef.current) {
        xrEngineRef.current.points = [];
        xrEngineRef.current.draggedPointIndex = null;
        xrEngineRef.current.hoveredHandleIndex = null;
        xrEngineRef.current.suppressTap(450);
      }
      setPoints([]);
      setDraggedHandleIndex(null);
      setHoveredHandleIndex(null);

      if (previousPoints.length > 0) {
        showToast("Measurement cleared", "info", {
          id: "clear-undo",
          durationMs: 6000,
          action: {
            label: "Undo",
            onClick: () => {
              handleUIControlInteraction();
              if (xrEngineRef.current) {
                xrEngineRef.current.points = previousPoints;
                xrEngineRef.current.draggedPointIndex = null;
                xrEngineRef.current.hoveredHandleIndex = null;
                xrEngineRef.current.suppressTap(450);
              }
              setPoints(previousPoints);
              dismissToast("clear-undo");
              showToast("Measurement restored", "success", {
                durationMs: 2500,
              });
            },
          },
        });
      }
    },
    [dismissToast, handleUIControlInteraction, points, showToast],
  );

  const handleCopyLink = useCallback(async () => {
    const url = window.location.href;
    let ok = false;
    try {
      if (navigator.clipboard?.writeText) {
        await navigator.clipboard.writeText(url);
        ok = true;
      } else {
        ok = legacyCopyText(url);
      }
    } catch {
      ok = legacyCopyText(url);
    }

    if (copyTimerRef.current !== null) {
      window.clearTimeout(copyTimerRef.current);
    }
    setCopyStatus(ok ? "copied" : "failed");
    if (!ok) {
      showToast("Copy failed", "warning");
    }
    copyTimerRef.current = window.setTimeout(() => {
      setCopyStatus("idle");
      copyTimerRef.current = null;
    }, 2500);
  }, [showToast]);

  useEffect(() => {
    if (!isARActive) return;
    const handleKeyDown = (e: KeyboardEvent) => {
      if (
        e.defaultPrevented ||
        e.repeat ||
        e.ctrlKey ||
        e.metaKey ||
        e.altKey ||
        (e.target instanceof HTMLElement &&
          e.target.closest(
            "input, textarea, select, button, [contenteditable]",
          ))
      ) {
        return;
      }
      if (e.key === "Escape") {
        e.preventDefault();
        xrEngineRef.current?.endAR();
      } else if (
        ["c", "r", "Delete"].includes(
          e.key.length === 1 ? e.key.toLowerCase() : e.key,
        ) &&
        points.length > 0
      ) {
        e.preventDefault();
        handleReset();
      }
    };
    window.addEventListener("keydown", handleKeyDown);
    return () => window.removeEventListener("keydown", handleKeyDown);
  }, [isARActive, points.length, handleReset]);

  // Concise 2–4 word AR status pill copy
  let statusIcon = <Crosshair size={16} aria-hidden="true" />;
  let statusMessage = "Tap to start";
  const isScanningClass = isScanning ? "scanning" : "";

  if (isScanning) {
    statusIcon = <Scan size={16} aria-hidden="true" />;
    statusMessage = "Move phone slowly";
  } else if (draggedHandleIndex !== null) {
    statusIcon = <Move size={16} aria-hidden="true" />;
    statusMessage = "Aim, tap to lock";
  } else if (hoveredHandleIndex !== null && points.length > 0) {
    statusIcon = <Hand size={16} aria-hidden="true" />;
    statusMessage = "Tap to move point";
  } else if (points.length === 0) {
    statusIcon = <Crosshair size={16} aria-hidden="true" />;
    statusMessage = "Tap to start";
  } else if (points.length === 1) {
    statusIcon = <Ruler size={16} aria-hidden="true" />;
    statusMessage = "Tap end point";
  } else if (points.length >= 2) {
    statusIcon = <CheckCircle2 size={16} aria-hidden="true" />;
    statusMessage = "Tap handle to edit";
  }

  return (
    <div className={`ar-app-root${isARActive ? " ar-app-root--active" : ""}`}>
      {/* 1. Main WebXR Fullscreen Canvas */}
      <canvas
        ref={xrCanvasRef}
        className="canvas-webxr-fullscreen"
        style={{ display: isARSupported && isARActive ? "block" : "none" }}
      />

      {/* 2. Tap-to-Start Launcher (user-initiated WebXR start + error recovery) */}
      {isARSupported && !isARActive && (
        <main className="tap-launcher-screen">
          <section className="launcher-card">
            <div className="launcher-badge" aria-hidden="true">
              <Camera size={32} strokeWidth={1.75} />
            </div>
            <h1>AR Ruler</h1>
            <p className="card-lead">
              Point your camera at a surface to measure distances in 3D space.
            </p>
            {arError && (
              <p className="ar-error-banner" role="alert">
                <AlertTriangle size={16} aria-hidden="true" />
                <span>{arError}</span>
              </p>
            )}
            <div className="card-actions">
              <button
                type="button"
                className="btn-cta-primary"
                onClick={handleStartAR}
              >
                {arError ? "Try again" : "Start AR"}
              </button>
            </div>
          </section>
        </main>
      )}

      {/* 3. Calm Single-Surface Unsupported Screen */}
      {isARSupported === false && (
        <main className="unsupported-screen">
          <section className="unsupported-card">
            <div className="unsupported-icon" aria-hidden="true">
              <Ruler size={32} strokeWidth={1.75} />
            </div>
            <h1>WebXR AR isn’t available here</h1>
            <p className="card-lead">
              Open this link in Chrome on an ARCore-compatible Android phone, or
              install AR Ruler from Google Play.
            </p>
            <div className="card-actions">
              <a
                className="btn-cta-primary"
                href={PLAY_STORE_URL}
                target="_blank"
                rel="noopener noreferrer"
              >
                <span>Get AR Ruler on Android</span>
                <ExternalLink size={16} aria-hidden="true" />
              </a>
              <button
                type="button"
                className="btn-cta-secondary"
                onClick={handleCopyLink}
              >
                {copyStatus === "copied" ? (
                  <Check size={16} aria-hidden="true" />
                ) : (
                  <Copy size={16} aria-hidden="true" />
                )}
                <span>
                  {copyStatus === "copied"
                    ? "Link copied"
                    : copyStatus === "failed"
                      ? "Copy failed"
                      : "Copy link"}
                </span>
              </button>
            </div>
            <span className="sr-only" role="status">
              {copyStatus === "copied"
                ? "Link copied"
                : copyStatus === "failed"
                  ? "Copy failed"
                  : ""}
            </span>
          </section>
        </main>
      )}

      {/* 4. Minimal In-AR Control Overlay */}
      {isARSupported && isARActive && (
        <div className="ar-minimal-overlay">
          <div
            className="ar-top-bar"
            onPointerDown={handleUIControlInteraction}
          >
            <button
              type="button"
              className="btn-ar-circle-icon btn-ar-exit"
              onClick={(e) => {
                handleUIControlInteraction(e);
                xrEngineRef.current?.endAR();
              }}
              onPointerDown={handleUIControlInteraction}
              title="Exit AR Mode"
              aria-label="Exit AR Mode"
            >
              <X size={20} strokeWidth={2.2} aria-hidden="true" />
            </button>

            <div className={`ar-status-pill ${isScanningClass}`} role="status">
              {isScanning ? (
                <span className="pulsing-scan-dot" aria-hidden="true" />
              ) : (
                <span className="ar-status-icon-wrapper">{statusIcon}</span>
              )}
              <span className="ar-status-text">{statusMessage}</span>
            </div>

            <button
              type="button"
              className={`btn-ar-circle-icon btn-ar-clear ${points.length > 0 ? "active" : ""}`}
              onClick={handleReset}
              onPointerDown={handleUIControlInteraction}
              disabled={points.length === 0}
              title={
                points.length > 0 ? "Clear Measurement" : "No points to clear"
              }
              aria-label="Clear Measurement"
            >
              <RotateCcw size={18} strokeWidth={2.2} aria-hidden="true" />
            </button>
          </div>

          <div
            className="ar-bottom-bar"
            onPointerDown={handleUIControlInteraction}
            onTouchStart={handleUIControlInteraction}
          >
            <div className="ar-unit-dropdown-wrapper">
              <select
                className="ar-unit-select"
                value={unit}
                onChange={(e) => {
                  handleUIControlInteraction(e);
                  const newUnit = e.target.value as DistanceUnit;
                  setUnit(newUnit);
                  if (xrEngineRef.current) {
                    xrEngineRef.current.setUnit(newUnit);
                  }
                }}
                onPointerDown={handleUIControlInteraction}
                onTouchStart={handleUIControlInteraction}
                aria-label="Select Measurement Unit"
              >
                <option value="m">Meters (m)</option>
                <option value="cm">Centimeters (cm)</option>
                <option value="in">Inches (in)</option>
                <option value="ft">Feet (ft)</option>
                <option value="mm">Millimeters (mm)</option>
                <option value="yd">Yards (yd)</option>
              </select>
              <div className="ar-unit-select-badge" aria-hidden="true">
                <span className="unit-label">{unit}</span>
                <ChevronDown
                  size={14}
                  strokeWidth={2.5}
                  className="unit-chevron"
                />
              </div>
            </div>
          </div>
        </div>
      )}

      {/* Toast Notifications */}
      <ToastContainer toasts={toasts} onDismiss={dismissToast} />
    </div>
  );
}
