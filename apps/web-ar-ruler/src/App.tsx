import React, {
  useState,
  useEffect,
  useRef,
  useCallback,
  useMemo,
} from "react";
import {
  Scan,
  Crosshair,
  Move,
  Hand,
  CheckCircle2,
  RotateCcw,
  Ruler,
  X,
  ChevronDown,
  ZoomIn,
  ZoomOut,
  Compass,
} from "lucide-react";
import {
  Point3D,
  DistanceUnit,
  AngleUnit,
  MeasurementMode,
  MeasurementRecord,
  evaluateMeasurement,
  snapPointToGrid,
} from "@plainoss/core";
import { WebXREngine } from "./xr/webxr-engine";
import {
  Renderer3D,
  CameraState,
  DARK_THEME,
  LIGHT_THEME,
} from "./canvas/renderer3d";
import { Header } from "./components/Header";
import { Toolbar } from "./components/Toolbar";
import { MetricsPanel } from "./components/MetricsPanel";
import { HistoryDrawer } from "./components/HistoryDrawer";
import { HelpModal } from "./components/HelpModal";
import { ToastContainer, ToastMessage } from "./components/Toast";
import { useTheme } from "./hooks/useTheme";
import {
  CAMERA_PRESETS,
  GEOMETRY_PRESETS,
  MAX_HISTORY_RECORDS,
  createMeasurementRecord,
  formatRecordClipboardText,
  loadHistoryFromStorage,
  placePointForMode,
  saveHistoryToStorage,
} from "./sandbox-state";
import "./index.css";

type PointerInteraction = "none" | "orbit" | "pan" | "drag-handle";

export function App() {
  const { themePref, resolvedTheme, toggleTheme } = useTheme();

  const [mode, setMode] = useState<MeasurementMode>("distance");
  const [unit, setUnit] = useState<DistanceUnit>("m");
  const [angleUnit, setAngleUnit] = useState<AngleUnit>("deg");
  const [snapToGrid, setSnapToGrid] = useState<boolean>(false);

  const [points, setPoints] = useState<Point3D[]>([]);
  const [hoverPoint, setHoverPoint] = useState<Point3D | null>(null);
  const [activePresetLabel, setActivePresetLabel] = useState<
    string | undefined
  >(undefined);

  const [isARSupported, setIsARSupported] = useState<boolean | null>(null);
  const [isARActive, setIsARActive] = useState<boolean>(false);
  const [isScanning, setIsScanning] = useState<boolean>(true);

  const [draggedHandleIndex, setDraggedHandleIndex] = useState<number | null>(
    null,
  );
  const [hoveredHandleIndex, setHoveredHandleIndex] = useState<number | null>(
    null,
  );

  const [history, setHistory] = useState<MeasurementRecord[]>(
    loadHistoryFromStorage,
  );
  const [isHistoryOpen, setIsHistoryOpen] = useState<boolean>(false);
  const [isHelpOpen, setIsHelpOpen] = useState<boolean>(false);
  const [toasts, setToasts] = useState<ToastMessage[]>([]);

  // Canvas & Engine References
  const xrCanvasRef = useRef<HTMLCanvasElement | null>(null);
  const xrEngineRef = useRef<WebXREngine | null>(null);
  const sandboxCanvasRef = useRef<HTMLCanvasElement | null>(null);
  const sandboxRendererRef = useRef<Renderer3D | null>(null);
  const savedCameraRef = useRef<CameraState | null>(null);
  const [cameraTick, setCameraTick] = useState(0);

  // Pointer interaction refs for 3D sandbox
  const pointerStateRef = useRef<{
    mode: PointerInteraction;
    downX: number;
    downY: number;
    lastX: number;
    lastY: number;
    didDrag: boolean;
    handleIndex: number | null;
  }>({
    mode: "none",
    downX: 0,
    downY: 0,
    lastX: 0,
    lastY: 0,
    didDrag: false,
    handleIndex: null,
  });

  // Live refs for WebXR callbacks
  const modeRef = useRef<MeasurementMode>(mode);
  const unitRef = useRef<DistanceUnit>(unit);
  const angleUnitRef = useRef<AngleUnit>(angleUnit);

  useEffect(() => {
    modeRef.current = mode;
    if (xrEngineRef.current) {
      xrEngineRef.current.setMode(mode);
    }
  }, [mode]);

  useEffect(() => {
    unitRef.current = unit;
    if (xrEngineRef.current) {
      xrEngineRef.current.setUnit(unit);
    }
  }, [unit]);

  useEffect(() => {
    angleUnitRef.current = angleUnit;
    if (xrEngineRef.current) {
      xrEngineRef.current.setAngleUnit(angleUnit);
    }
  }, [angleUnit]);

  // Persist history
  useEffect(() => {
    saveHistoryToStorage(history);
  }, [history]);

  // Toast Helper
  const showToast = useCallback(
    (text: string, type: "info" | "success" | "warning" = "info") => {
      const id = Date.now().toString() + Math.random().toString(36).slice(2, 5);
      setToasts((prev) => [...prev.slice(-3), { id, text, type }]);
      setTimeout(() => {
        setToasts((prev) => prev.filter((t) => t.id !== id));
      }, 2600);
    },
    [],
  );

  const dismissToast = useCallback((id: string) => {
    setToasts((prev) => prev.filter((t) => t.id !== id));
  }, []);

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
          ".ar-bottom-bar, .ar-top-bar, .toast-container, button, select",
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

  // Initialize WebXR Engine
  const initEngine = useCallback(
    (canvas: HTMLCanvasElement) => {
      if (xrEngineRef.current) return xrEngineRef.current;
      const engine = new WebXREngine(canvas, {
        onPointPlaced: (_p, currentPts) => {
          setPoints([...currentPts]);
          setActivePresetLabel(undefined);
          const summary = evaluateMeasurement(
            modeRef.current,
            currentPts,
            unitRef.current,
            angleUnitRef.current,
          );
          if (summary.isComplete) {
            showToast(`${summary.label}: ${summary.formatted}`, "success");
          } else {
            showToast(
              `Point ${currentPts.length} placed. Aim & tap for next point`,
              "info",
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
          setDraggedHandleIndex(grabIdx);
          setPoints([...currentPts]);
          showToast(`Moving Point ${grabIdx + 1}. Aim & tap to lock`, "info");
        },
        onHandleMoved: (_idx, currentPts) => {
          setPoints([...currentPts]);
        },
        onHandleDropped: (_dropIdx, currentPts) => {
          setDraggedHandleIndex(null);
          setPoints([...currentPts]);
          const summary = evaluateMeasurement(
            modeRef.current,
            currentPts,
            unitRef.current,
            angleUnitRef.current,
          );
          if (summary.isComplete) {
            showToast(`Updated: ${summary.formatted}`, "success");
          }
        },
        onSessionStarted: () => {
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
      engine.setMode(modeRef.current);
      engine.setAngleUnit(angleUnitRef.current);
      xrEngineRef.current = engine;
      return engine;
    },
    [showToast],
  );

  const handleStartAR = useCallback(async () => {
    try {
      if (!xrCanvasRef.current) return;
      const engine = initEngine(xrCanvasRef.current);
      const rootOverlay = document.getElementById("root") || document.body;
      await engine.startAR(rootOverlay as HTMLElement);
    } catch (err: unknown) {
      const name =
        err && typeof err === "object" && "name" in err
          ? (err as { name: string }).name
          : "";
      if (name !== "SecurityError") {
        showToast("Unable to start WebXR AR session on this device", "warning");
      }
    }
  }, [initEngine, showToast]);

  const handleToggleAR = useCallback(() => {
    if (isARActive) {
      xrEngineRef.current?.endAR();
    } else {
      handleStartAR();
    }
  }, [isARActive, handleStartAR]);

  // Check WebXR support on mount (never forces blocking takeover if unavailable)
  useEffect(() => {
    let active = true;
    WebXREngine.isSupported().then((supported) => {
      if (!active) return;
      setIsARSupported(supported);
      if (supported && xrCanvasRef.current) {
        try {
          initEngine(xrCanvasRef.current);
        } catch {
          setIsARSupported(false);
        }
      }
    });
    return () => {
      active = false;
    };
  }, [initEngine]);

  // Initialize & resize 3D Sandbox Renderer
  useEffect(() => {
    if (isARActive) return;
    const canvas = sandboxCanvasRef.current;
    if (!canvas) return;

    let renderer: Renderer3D;
    try {
      renderer = new Renderer3D(canvas, savedCameraRef.current ?? undefined);
      sandboxRendererRef.current = renderer;
    } catch {
      sandboxRendererRef.current = null;
      return;
    }

    const handleResize = () => {
      renderer.resize();
      setCameraTick((t) => t + 1);
    };
    handleResize();

    let cleanupResize: () => void;
    if (typeof ResizeObserver !== "undefined") {
      const ro = new ResizeObserver(handleResize);
      ro.observe(canvas);
      cleanupResize = () => ro.disconnect();
    } else {
      window.addEventListener("resize", handleResize);
      cleanupResize = () => window.removeEventListener("resize", handleResize);
    }

    return () => {
      cleanupResize();
      savedCameraRef.current = {
        yaw: renderer.camera.yaw,
        pitch: renderer.camera.pitch,
        distance: renderer.camera.distance,
        target: { ...renderer.camera.target },
      };
      if (sandboxRendererRef.current === renderer) {
        sandboxRendererRef.current = null;
      }
    };
  }, [isARActive]);

  // Render 3D Sandbox whenever state or theme changes
  useEffect(() => {
    if (isARActive) return;
    const renderer = sandboxRendererRef.current;
    if (!renderer) return;
    renderer.theme = resolvedTheme === "light" ? LIGHT_THEME : DARK_THEME;
    renderer.render(
      points,
      hoverPoint,
      mode,
      unit,
      angleUnit,
      hoveredHandleIndex,
      draggedHandleIndex,
    );
  }, [
    isARActive,
    resolvedTheme,
    points,
    hoverPoint,
    mode,
    unit,
    angleUnit,
    hoveredHandleIndex,
    draggedHandleIndex,
    cameraTick,
  ]);

  // Measurement Actions
  const handleSelectMode = useCallback((nextMode: MeasurementMode) => {
    setMode(nextMode);
    setPoints([]);
    setHoverPoint(null);
    setActivePresetLabel(undefined);
    setDraggedHandleIndex(null);
    setHoveredHandleIndex(null);
    if (xrEngineRef.current) {
      xrEngineRef.current.points = [];
      xrEngineRef.current.setMode(nextMode);
    }
  }, []);

  const handleUndo = useCallback(() => {
    setPoints((prev) => {
      if (prev.length === 0) return prev;
      const next = prev.slice(0, -1);
      if (xrEngineRef.current) {
        xrEngineRef.current.points = next;
      }
      return next;
    });
    setActivePresetLabel(undefined);
  }, []);

  const handleClear = useCallback(
    (e?: React.SyntheticEvent) => {
      handleUIControlInteraction(e);
      if (xrEngineRef.current) {
        xrEngineRef.current.points = [];
        xrEngineRef.current.draggedPointIndex = null;
        xrEngineRef.current.hoveredHandleIndex = null;
        xrEngineRef.current.suppressTap(450);
      }
      setPoints([]);
      setHoverPoint(null);
      setActivePresetLabel(undefined);
      setDraggedHandleIndex(null);
      setHoveredHandleIndex(null);
      showToast("Measurement cleared", "info");
    },
    [handleUIControlInteraction, showToast],
  );

  const handleToggleSnap = useCallback(() => {
    setSnapToGrid((prev) => {
      const next = !prev;
      showToast(
        next ? "Grid snap enabled (0.5 m)" : "Grid snap disabled",
        "info",
      );
      return next;
    });
  }, [showToast]);

  const handleLoadPreset = useCallback(
    (presetKey: string) => {
      const preset = GEOMETRY_PRESETS[presetKey];
      if (!preset) return;
      setMode(preset.mode);
      setPoints(preset.points.map((p) => ({ ...p })));
      setHoverPoint(null);
      setActivePresetLabel(preset.label);
      setDraggedHandleIndex(null);
      setHoveredHandleIndex(null);
      if (xrEngineRef.current) {
        xrEngineRef.current.setMode(preset.mode);
        xrEngineRef.current.points = preset.points.map((p) => ({ ...p }));
      }
      sandboxRendererRef.current?.fitPoints(preset.points);
      setCameraTick((t) => t + 1);
      showToast(`Loaded preset: ${preset.label}`, "success");
    },
    [showToast],
  );

  const handleCopyText = useCallback(
    async (text: string, label: string) => {
      try {
        await navigator.clipboard.writeText(text);
        showToast(`Copied ${label}: ${text}`, "success");
      } catch {
        showToast(`Ready to copy: ${text}`, "info");
      }
    },
    [showToast],
  );

  const handleSaveMeasurement = useCallback(() => {
    const summary = evaluateMeasurement(mode, points, unit, angleUnit, null);
    if (!summary.isComplete) {
      showToast(
        `Place at least ${summary.minimumPoints} points to save`,
        "warning",
      );
      return;
    }
    const record = createMeasurementRecord(
      mode,
      points,
      unit,
      angleUnit,
      activePresetLabel,
    );
    setHistory((prev) => [record, ...prev].slice(0, MAX_HISTORY_RECORDS));
    showToast(`Saved ${record.formatted} to History`, "success");
  }, [mode, points, unit, angleUnit, activePresetLabel, showToast]);

  const handleDeleteRecord = useCallback(
    (id: string) => {
      setHistory((prev) => prev.filter((item) => item.id !== id));
      showToast("Measurement deleted", "info");
    },
    [showToast],
  );

  const handleClearHistory = useCallback(() => {
    setHistory([]);
    showToast("History cleared", "info");
  }, [showToast]);

  const handleCopyRecord = useCallback(
    async (record: MeasurementRecord) => {
      const text = formatRecordClipboardText(record);
      try {
        await navigator.clipboard.writeText(text);
        showToast(`Copied: ${record.formatted}`, "success");
      } catch {
        showToast(text, "info");
      }
    },
    [showToast],
  );

  const handleCopyAllHistory = useCallback(async () => {
    if (history.length === 0) return;
    const text = history.map(formatRecordClipboardText).join("\n");
    try {
      await navigator.clipboard.writeText(text);
      showToast(`Copied ${history.length} measurements`, "success");
    } catch {
      showToast("Clipboard unavailable in this browser", "warning");
    }
  }, [history, showToast]);

  const handleRestoreRecord = useCallback(
    (record: MeasurementRecord) => {
      setMode(record.mode);
      setPoints(record.points.map((p) => ({ ...p })));
      setHoverPoint(null);
      setActivePresetLabel(record.label);
      setIsHistoryOpen(false);
      sandboxRendererRef.current?.fitPoints(record.points);
      setCameraTick((t) => t + 1);
      showToast(`Loaded ${record.formatted}`, "success");
    },
    [showToast],
  );

  // Camera controls
  const applyCameraPreset = useCallback(
    (presetName: "iso" | "top" | "front") => {
      const renderer = sandboxRendererRef.current;
      if (!renderer) return;
      const preset = CAMERA_PRESETS[presetName];
      renderer.camera = {
        yaw: preset.yaw,
        pitch: preset.pitch,
        distance: preset.distance,
        target: { ...preset.target },
      };
      setCameraTick((t) => t + 1);
    },
    [],
  );

  const adjustZoom = useCallback((factor: number) => {
    const renderer = sandboxRendererRef.current;
    if (!renderer) return;
    renderer.camera.distance = Math.max(
      1.2,
      Math.min(16, renderer.camera.distance * factor),
    );
    setCameraTick((t) => t + 1);
  }, []);

  // Sandbox pointer handlers
  const getCanvasCoords = (
    e:
      | React.PointerEvent<HTMLCanvasElement>
      | React.WheelEvent<HTMLCanvasElement>,
  ) => {
    const rect = e.currentTarget.getBoundingClientRect();
    return {
      x: e.clientX - rect.left,
      y: e.clientY - rect.top,
    };
  };

  const resolveGroundPoint = useCallback(
    (sx: number, sy: number, planeY: number = 0): Point3D | null => {
      const renderer = sandboxRendererRef.current;
      if (!renderer) return null;
      const raw = renderer.unprojectGround(sx, sy, planeY);
      if (!raw) return null;
      if (!snapToGrid) return raw;
      const snapped = snapPointToGrid(raw, 0.5);
      return { x: snapped.x, y: planeY, z: snapped.z };
    },
    [snapToGrid],
  );

  const handleSandboxPointerDown = (
    e: React.PointerEvent<HTMLCanvasElement>,
  ) => {
    const renderer = sandboxRendererRef.current;
    if (!renderer) return;
    const { x, y } = getCanvasCoords(e);
    const handleIdx = renderer.findHandleAtScreen(points, x, y, 20);

    e.currentTarget.setPointerCapture?.(e.pointerId);

    if (handleIdx !== null && e.button === 0 && !e.shiftKey) {
      pointerStateRef.current = {
        mode: "drag-handle",
        downX: x,
        downY: y,
        lastX: x,
        lastY: y,
        didDrag: false,
        handleIndex: handleIdx,
      };
      setDraggedHandleIndex(handleIdx);
      return;
    }

    const isPan = e.button === 2 || e.shiftKey;
    pointerStateRef.current = {
      mode: isPan ? "pan" : "orbit",
      downX: x,
      downY: y,
      lastX: x,
      lastY: y,
      didDrag: false,
      handleIndex: null,
    };
  };

  const handleSandboxPointerMove = (
    e: React.PointerEvent<HTMLCanvasElement>,
  ) => {
    const renderer = sandboxRendererRef.current;
    if (!renderer) return;
    const { x, y } = getCanvasCoords(e);
    const ps = pointerStateRef.current;

    if (ps.mode === "drag-handle" && ps.handleIndex !== null) {
      const idx = ps.handleIndex;
      const basePlaneY = points[idx]?.y ?? 0;
      const nextPt = resolveGroundPoint(x, y, basePlaneY);
      if (nextPt) {
        setPoints((prev) => prev.map((pt, i) => (i === idx ? nextPt : pt)));
      }
      ps.didDrag = true;
      ps.lastX = x;
      ps.lastY = y;
      return;
    }

    if (ps.mode === "orbit") {
      const dx = x - ps.lastX;
      const dy = y - ps.lastY;
      if (Math.hypot(x - ps.downX, y - ps.downY) > 4) {
        ps.didDrag = true;
      }
      renderer.camera.yaw += dx * 0.008;
      renderer.camera.pitch = Math.max(
        0.12,
        Math.min(Math.PI / 2 - 0.04, renderer.camera.pitch + dy * 0.008),
      );
      ps.lastX = x;
      ps.lastY = y;
      setCameraTick((t) => t + 1);
      return;
    }

    if (ps.mode === "pan") {
      const dx = x - ps.lastX;
      const dy = y - ps.lastY;
      if (Math.hypot(x - ps.downX, y - ps.downY) > 4) {
        ps.didDrag = true;
      }
      const scale = renderer.camera.distance * 0.0022;
      const cosY = Math.cos(renderer.camera.yaw);
      const sinY = Math.sin(renderer.camera.yaw);
      renderer.camera.target.x -= (dx * cosY + dy * sinY) * scale;
      renderer.camera.target.z -= (-dx * sinY + dy * cosY) * scale;
      ps.lastX = x;
      ps.lastY = y;
      setCameraTick((t) => t + 1);
      return;
    }

    // Hover feedback when no button is held
    const nearHandle = renderer.findHandleAtScreen(points, x, y, 18);
    setHoveredHandleIndex(nearHandle);
    if (nearHandle !== null) {
      setHoverPoint(null);
    } else {
      setHoverPoint(resolveGroundPoint(x, y, 0));
    }
  };

  const resetPointerState = () => {
    pointerStateRef.current = {
      mode: "none",
      downX: 0,
      downY: 0,
      lastX: 0,
      lastY: 0,
      didDrag: false,
      handleIndex: null,
    };
  };

  const handleSandboxPointerUp = (e: React.PointerEvent<HTMLCanvasElement>) => {
    const ps = pointerStateRef.current;
    const { x, y } = getCanvasCoords(e);

    try {
      e.currentTarget.releasePointerCapture?.(e.pointerId);
    } catch {
      // Ignore if pointer was not captured
    }

    if (ps.mode === "drag-handle") {
      setDraggedHandleIndex(null);
    } else if (ps.mode === "orbit" && !ps.didDrag && e.button === 0) {
      const pt = resolveGroundPoint(x, y, 0);
      if (pt) {
        setPoints((prev) => placePointForMode(mode, prev, pt));
        setActivePresetLabel(undefined);
      }
    }

    resetPointerState();
  };

  const handleSandboxPointerCancel = (
    e: React.PointerEvent<HTMLCanvasElement>,
  ) => {
    try {
      e.currentTarget.releasePointerCapture?.(e.pointerId);
    } catch {
      // Ignore if pointer was not captured
    }

    setDraggedHandleIndex(null);
    resetPointerState();
  };

  const handleSandboxPointerLeave = () => {
    if (pointerStateRef.current.mode === "none") {
      setHoverPoint(null);
      setHoveredHandleIndex(null);
    }
  };

  const handleSandboxWheel = (e: React.WheelEvent<HTMLCanvasElement>) => {
    const renderer = sandboxRendererRef.current;
    if (!renderer) return;
    renderer.camera.distance = Math.max(
      1.2,
      Math.min(16, renderer.camera.distance + e.deltaY * 0.004),
    );
    setCameraTick((t) => t + 1);
  };

  const handleCanvasKeyDown = (e: React.KeyboardEvent<HTMLCanvasElement>) => {
    if (e.key === " " || e.key === "Enter") {
      e.preventDefault();
      const targetPt =
        hoverPoint ??
        (sandboxRendererRef.current
          ? { ...sandboxRendererRef.current.camera.target, y: 0 }
          : { x: 0, y: 0, z: 0 });
      const pt = snapToGrid ? snapPointToGrid(targetPt, 0.5) : targetPt;
      setPoints((prev) => placePointForMode(mode, prev, pt));
      setActivePresetLabel(undefined);
    }
  };

  // Global keyboard shortcuts
  useEffect(() => {
    const handleKeyDown = (e: KeyboardEvent) => {
      if (
        e.defaultPrevented ||
        e.repeat ||
        e.ctrlKey ||
        e.metaKey ||
        e.altKey ||
        (e.target instanceof HTMLElement &&
          e.target.closest("input, textarea, select, [contenteditable]"))
      ) {
        return;
      }

      if (document.querySelector("dialog[open]")) {
        return;
      }

      const key = e.key.length === 1 ? e.key.toLowerCase() : e.key;

      if (isARActive && key === "Escape") {
        e.preventDefault();
        xrEngineRef.current?.endAR();
        return;
      }

      if (key === "1") {
        e.preventDefault();
        handleSelectMode("distance");
      } else if (key === "2") {
        e.preventDefault();
        handleSelectMode("path");
      } else if (key === "3") {
        e.preventDefault();
        handleSelectMode("polygon");
      } else if (key === "4") {
        e.preventDefault();
        handleSelectMode("angle");
      } else if (key === "s") {
        e.preventDefault();
        handleToggleSnap();
      } else if (key === "z" && points.length > 0) {
        e.preventDefault();
        handleUndo();
      } else if (key === "?" || key === "h") {
        e.preventDefault();
        setIsHelpOpen(true);
      } else if (
        ["c", "r", "Delete", "Backspace", "Escape"].includes(key) &&
        points.length > 0
      ) {
        e.preventDefault();
        handleClear();
      }
    };

    window.addEventListener("keydown", handleKeyDown);
    return () => window.removeEventListener("keydown", handleKeyDown);
  }, [
    isARActive,
    points.length,
    handleSelectMode,
    handleToggleSnap,
    handleUndo,
    handleClear,
  ]);

  // Dynamic AR Status Pill
  const arStatus = useMemo(() => {
    if (isScanning) {
      return {
        icon: <Scan size={16} aria-hidden="true" />,
        message: "Move phone slowly to detect surface...",
        scanning: true,
      };
    }
    if (draggedHandleIndex !== null) {
      return {
        icon: <Move size={16} aria-hidden="true" />,
        message: `Moving Point ${draggedHandleIndex + 1} — Aim & tap to lock`,
        scanning: false,
      };
    }
    if (hoveredHandleIndex !== null && points.length > 0) {
      return {
        icon: <Hand size={16} aria-hidden="true" />,
        message: `Tap to grab Point ${hoveredHandleIndex + 1} & edit`,
        scanning: false,
      };
    }
    if (points.length === 0) {
      return {
        icon: <Crosshair size={16} aria-hidden="true" />,
        message: "Surface detected — Tap to set Point 1",
        scanning: false,
      };
    }
    const summary = evaluateMeasurement(mode, points, unit, angleUnit);
    if (!summary.isComplete) {
      return {
        icon: <Ruler size={16} aria-hidden="true" />,
        message: `Point ${points.length} set — Tap for next point`,
        scanning: false,
      };
    }
    return {
      icon: <CheckCircle2 size={16} aria-hidden="true" />,
      message: `${summary.formatted} (Aim at handle to edit)`,
      scanning: false,
    };
  }, [
    isScanning,
    draggedHandleIndex,
    hoveredHandleIndex,
    points,
    mode,
    unit,
    angleUnit,
  ]);

  const sandboxCursor =
    draggedHandleIndex !== null
      ? "grabbing"
      : hoveredHandleIndex !== null
        ? "grab"
        : "crosshair";

  return (
    <div className="ar-app-root">
      {/* Main WebXR WebGL Canvas (visible during active AR) */}
      <canvas
        ref={xrCanvasRef}
        className="canvas-webxr-fullscreen"
        style={{ display: isARActive ? "block" : "none" }}
      />

      {/* Interactive 3D Sandbox Shell (default on non-WebXR browsers & pre-AR) */}
      {!isARActive && (
        <div className="sandbox-shell">
          <Header
            themePref={themePref}
            onToggleTheme={toggleTheme}
            isARSupported={isARSupported}
            isARActive={isARActive}
            onToggleAR={handleToggleAR}
            onOpenHelp={() => setIsHelpOpen(true)}
            onOpenHistory={() => setIsHistoryOpen(true)}
            historyCount={history.length}
          />

          <div className="toolbar-strip">
            <Toolbar
              mode={mode}
              onSelectMode={handleSelectMode}
              unit={unit}
              onSelectUnit={setUnit}
              angleUnit={angleUnit}
              onSelectAngleUnit={setAngleUnit}
              pointCount={points.length}
              onUndo={handleUndo}
              onClear={() => handleClear()}
              snapToGrid={snapToGrid}
              onToggleSnap={handleToggleSnap}
              onLoadPreset={handleLoadPreset}
            />
          </div>

          <main className="sandbox-stage" id="main">
            <div className="sandbox-canvas-wrap">
              <canvas
                id="sandbox-canvas"
                ref={sandboxCanvasRef}
                className="sandbox-canvas"
                style={{ cursor: sandboxCursor }}
                tabIndex={0}
                aria-label="Interactive 3D measurement canvas. Click on the grid to place points, drag handles to adjust, or drag empty space to orbit."
                onPointerDown={handleSandboxPointerDown}
                onPointerMove={handleSandboxPointerMove}
                onPointerUp={handleSandboxPointerUp}
                onPointerCancel={handleSandboxPointerCancel}
                onPointerLeave={handleSandboxPointerLeave}
                onWheel={handleSandboxWheel}
                onContextMenu={(e) => e.preventDefault()}
                onKeyDown={handleCanvasKeyDown}
              />

              {/* Top-left subtle sandbox guide pill */}
              <div className="sandbox-hint-pill" aria-hidden="true">
                {draggedHandleIndex !== null
                  ? `Dragging P${draggedHandleIndex + 1}`
                  : hoveredHandleIndex !== null
                    ? `Drag P${hoveredHandleIndex + 1} to adjust`
                    : "Click grid to place • Drag space to orbit"}
              </div>

              {/* Camera Controls HUD */}
              <div
                className="camera-controls-bar"
                role="group"
                aria-label="3D Camera View Controls"
              >
                <button
                  type="button"
                  className="btn btn-secondary btn-xs"
                  onClick={() => applyCameraPreset("iso")}
                  title="Isometric 3D View"
                >
                  <Compass size={13} aria-hidden="true" />
                  <span>Iso</span>
                </button>
                <button
                  type="button"
                  className="btn btn-secondary btn-xs"
                  onClick={() => applyCameraPreset("top")}
                  title="Top-Down Plan View"
                >
                  <span>Top</span>
                </button>
                <button
                  type="button"
                  className="btn btn-secondary btn-xs"
                  onClick={() => adjustZoom(0.82)}
                  aria-label="Zoom In"
                  title="Zoom In"
                >
                  <ZoomIn size={13} aria-hidden="true" />
                </button>
                <button
                  type="button"
                  className="btn btn-secondary btn-xs"
                  onClick={() => adjustZoom(1.22)}
                  aria-label="Zoom Out"
                  title="Zoom Out"
                >
                  <ZoomOut size={13} aria-hidden="true" />
                </button>
              </div>
            </div>

            {/* Live Metrics HUD */}
            <div className="metrics-dock">
              <MetricsPanel
                points={points}
                hoverPoint={hoverPoint}
                mode={mode}
                unit={unit}
                angleUnit={angleUnit}
                onCopy={handleCopyText}
                onSave={handleSaveMeasurement}
              />
            </div>
          </main>
        </div>
      )}

      {/* In-AR Control Overlay */}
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
              <X size={20} strokeWidth={2.2} />
            </button>

            <div
              className={`ar-status-pill ${arStatus.scanning ? "scanning" : ""}`}
            >
              {arStatus.scanning ? (
                <span className="pulsing-scan-dot" aria-hidden="true" />
              ) : (
                <span className="ar-status-icon-wrapper">{arStatus.icon}</span>
              )}
              <span className="ar-status-text">{arStatus.message}</span>
            </div>

            <button
              type="button"
              className={`btn-ar-circle-icon btn-ar-clear ${points.length > 0 ? "active" : ""}`}
              onClick={handleClear}
              onPointerDown={handleUIControlInteraction}
              disabled={points.length === 0}
              title={
                points.length > 0 ? "Clear Measurement" : "No points to clear"
              }
              aria-label="Clear Measurement"
            >
              <RotateCcw size={18} strokeWidth={2.2} />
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
                value={mode}
                onChange={(e) => {
                  handleUIControlInteraction(e);
                  handleSelectMode(e.target.value as MeasurementMode);
                }}
                aria-label="Select Measurement Mode"
              >
                <option value="distance">Distance</option>
                <option value="path">Path</option>
                <option value="polygon">Area</option>
                <option value="angle">Angle</option>
              </select>
              <div className="ar-unit-select-badge" aria-hidden="true">
                <span className="unit-label">{mode.toUpperCase()}</span>
                <ChevronDown
                  size={14}
                  strokeWidth={2.5}
                  className="unit-chevron"
                />
              </div>
            </div>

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
                <option value="mm">Millimeters (mm)</option>
                <option value="in">Inches (in)</option>
                <option value="ft">Feet (ft)</option>
                <option value="yd">Yards (yd)</option>
              </select>
              <div className="ar-unit-select-badge" aria-hidden="true">
                <span className="unit-label">{unit.toUpperCase()}</span>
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

      {/* History Drawer & Help Modal */}
      <HistoryDrawer
        isOpen={isHistoryOpen}
        onClose={() => setIsHistoryOpen(false)}
        records={history}
        onDeleteRecord={handleDeleteRecord}
        onClearAll={handleClearHistory}
        onCopyRecord={handleCopyRecord}
        onCopyAll={handleCopyAllHistory}
        onRestoreRecord={handleRestoreRecord}
      />

      <HelpModal isOpen={isHelpOpen} onClose={() => setIsHelpOpen(false)} />

      {/* Toast Notifications */}
      <ToastContainer toasts={toasts} onDismiss={dismissToast} />
    </div>
  );
}
