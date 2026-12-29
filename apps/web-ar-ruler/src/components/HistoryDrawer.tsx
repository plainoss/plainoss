import React, { useEffect, useRef } from "react";
import { X, Copy, Trash2, Ruler, RotateCcw } from "lucide-react";
import { MeasurementRecord } from "@plainoss/core";

interface HistoryDrawerProps {
  isOpen: boolean;
  onClose: () => void;
  records: MeasurementRecord[];
  onDeleteRecord: (id: string) => void;
  onClearAll: () => void;
  onCopyRecord: (record: MeasurementRecord) => void;
  onCopyAll: () => void;
  onRestoreRecord?: (record: MeasurementRecord) => void;
}

export const HistoryDrawer: React.FC<HistoryDrawerProps> = ({
  isOpen,
  onClose,
  records,
  onDeleteRecord,
  onClearAll,
  onCopyRecord,
  onCopyAll,
  onRestoreRecord,
}) => {
  const dialogRef = useRef<HTMLDialogElement | null>(null);

  useEffect(() => {
    const dialog = dialogRef.current;
    if (!dialog) return;

    if (isOpen && !dialog.open) {
      dialog.showModal();
    } else if (!isOpen && dialog.open) {
      dialog.close();
    }
  }, [isOpen]);

  useEffect(() => {
    const dialog = dialogRef.current;
    if (!dialog) return;

    const handleClose = () => {
      if (isOpen) {
        onClose();
      }
    };
    dialog.addEventListener("close", handleClose);

    // Fallback light-dismiss for browsers without closedby="any"
    if (!("closedBy" in HTMLDialogElement.prototype)) {
      const isOutside = (event: PointerEvent) => {
        const panel = dialog.querySelector(".drawer-panel");
        const rect = (panel ?? dialog).getBoundingClientRect();
        return (
          event.clientX < rect.left ||
          event.clientX > rect.right ||
          event.clientY < rect.top ||
          event.clientY > rect.bottom
        );
      };
      let pressedOutside = false;
      const onDown = (event: PointerEvent) => {
        pressedOutside = isOutside(event);
      };
      const onUp = (event: PointerEvent) => {
        if (pressedOutside && isOutside(event)) {
          dialog.close();
        }
      };
      dialog.addEventListener("pointerdown", onDown);
      dialog.addEventListener("pointerup", onUp);
      return () => {
        dialog.removeEventListener("close", handleClose);
        dialog.removeEventListener("pointerdown", onDown);
        dialog.removeEventListener("pointerup", onUp);
      };
    }

    return () => {
      dialog.removeEventListener("close", handleClose);
    };
  }, [isOpen, onClose]);

  return (
    <dialog
      ref={dialogRef}
      className="drawer-dialog"
      aria-labelledby="history-title"
      {...({ closedby: "any" } as Record<string, string>)}
    >
      <aside className="drawer-panel">
        <div className="drawer-header">
          <h1 id="history-title">Measurement History</h1>
          <button
            type="button"
            className="btn-icon"
            onClick={() => dialogRef.current?.close()}
            aria-label="Close history panel"
            autoFocus
          >
            <X size={18} aria-hidden="true" />
          </button>
        </div>

        <div className="drawer-toolbar">
          <button
            type="button"
            className="btn btn-secondary btn-sm"
            onClick={onCopyAll}
            disabled={records.length === 0}
          >
            <Copy size={14} aria-hidden="true" />
            <span>Copy All</span>
          </button>
          <button
            type="button"
            className="btn btn-danger btn-sm"
            onClick={onClearAll}
            disabled={records.length === 0}
          >
            <Trash2 size={14} aria-hidden="true" />
            <span>Clear History</span>
          </button>
        </div>

        <div className="drawer-list">
          {records.length === 0 ? (
            <div className="empty-state">
              <span className="empty-icon" aria-hidden="true">
                <Ruler size={36} strokeWidth={1.5} />
              </span>
              <p>No saved measurements yet.</p>
              <span className="empty-sub">
                Place points and click &ldquo;Save&rdquo; to log measurements
                here.
              </span>
            </div>
          ) : (
            records.map((r) => (
              <article key={r.id} className="history-card">
                <div className="history-card-header">
                  <span className="history-mode-tag">
                    {r.mode.toUpperCase()}
                  </span>
                  <span className="history-time">
                    {new Date(r.timestamp).toLocaleTimeString()}
                  </span>
                </div>
                <div className="history-value">{r.formatted}</div>
                <div className="history-points-info">
                  {r.points.length} points • {r.label || "Standard Measurement"}
                </div>
                <div className="history-card-actions">
                  {onRestoreRecord && (
                    <button
                      type="button"
                      className="btn btn-secondary btn-xs"
                      onClick={() => onRestoreRecord(r)}
                      title="Load this measurement onto the 3D canvas"
                    >
                      <RotateCcw size={12} aria-hidden="true" />
                      <span>Load</span>
                    </button>
                  )}
                  <button
                    type="button"
                    className="btn btn-secondary btn-xs"
                    onClick={() => onCopyRecord(r)}
                  >
                    <Copy size={12} aria-hidden="true" />
                    <span>Copy</span>
                  </button>
                  <button
                    type="button"
                    className="btn btn-danger btn-xs"
                    onClick={() => onDeleteRecord(r.id)}
                  >
                    <Trash2 size={12} aria-hidden="true" />
                    <span>Delete</span>
                  </button>
                </div>
              </article>
            ))
          )}
        </div>
      </aside>
    </dialog>
  );
};
