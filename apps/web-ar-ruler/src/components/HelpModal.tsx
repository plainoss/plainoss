import React, { useEffect, useRef } from "react";
import { X, Gamepad2, Smartphone, Keyboard } from "lucide-react";

interface HelpModalProps {
  isOpen: boolean;
  onClose: () => void;
}

export const HelpModal: React.FC<HelpModalProps> = ({ isOpen, onClose }) => {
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

    if (!("closedBy" in HTMLDialogElement.prototype)) {
      const isOutside = (event: PointerEvent) => {
        const rect = dialog.getBoundingClientRect();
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
      className="modal-dialog"
      aria-labelledby="help-title"
      {...({ closedby: "any" } as Record<string, string>)}
    >
      <div className="modal-content">
        <div className="modal-header">
          <h1 id="help-title">AR Ruler Instructions &amp; Shortcuts</h1>
          <button
            type="button"
            className="btn-icon"
            onClick={() => dialogRef.current?.close()}
            aria-label="Close dialog"
            autoFocus
          >
            <X size={18} aria-hidden="true" />
          </button>
        </div>

        <div className="modal-body">
          <section className="help-section">
            <h2>
              <Gamepad2
                size={18}
                className="help-header-icon"
                aria-hidden="true"
              />
              <span>3D Sandbox Controls</span>
            </h2>
            <ul>
              <li>
                <strong>Click on Grid:</strong> Place measurement point
              </li>
              <li>
                <strong>Drag Point Handle:</strong> Reposition any placed point
              </li>
              <li>
                <strong>Drag Empty Space:</strong> Orbit / Rotate 3D camera
              </li>
              <li>
                <strong>Right-Click + Drag / Shift + Drag:</strong> Pan camera
                target
              </li>
              <li>
                <strong>Scroll Wheel:</strong> Zoom in and out
              </li>
            </ul>
          </section>

          <section className="help-section">
            <h2>
              <Smartphone
                size={18}
                className="help-header-icon"
                aria-hidden="true"
              />
              <span>WebXR Augmented Reality (Mobile Chrome)</span>
            </h2>
            <ul>
              <li>
                Tap <strong>&ldquo;Start AR&rdquo;</strong> on compatible
                Android Chrome or WebXR devices with Hit-Test.
              </li>
              <li>
                Point the camera at a flat surface (floor, table, wall) to lock
                the spatial reticle.
              </li>
              <li>
                Tap the screen to anchor 3D points or drag existing handles.
              </li>
            </ul>
          </section>

          <section className="help-section">
            <h2>
              <Keyboard
                size={18}
                className="help-header-icon"
                aria-hidden="true"
              />
              <span>Keyboard Shortcuts</span>
            </h2>
            <div className="shortcuts-grid">
              <kbd className="kbd">1</kbd> <span>Distance Mode</span>
              <kbd className="kbd">2</kbd> <span>Continuous Path Mode</span>
              <kbd className="kbd">3</kbd> <span>Polygon Area Mode</span>
              <kbd className="kbd">4</kbd> <span>Angle Mode</span>
              <kbd className="kbd">S</kbd> <span>Toggle Snap to Grid</span>
              <kbd className="kbd">Z</kbd> <span>Undo Last Point</span>
              <kbd className="kbd">C / R / Del</kbd>{" "}
              <span>Clear All Points</span>
              <kbd className="kbd">Esc</kbd>{" "}
              <span>Close Overlay / Exit AR / Clear</span>
              <kbd className="kbd">? / H</kbd> <span>Open Help</span>
            </div>
          </section>
        </div>

        <div className="modal-footer">
          <button
            type="button"
            className="btn btn-primary"
            onClick={() => dialogRef.current?.close()}
          >
            Got it
          </button>
        </div>
      </div>
    </dialog>
  );
};
