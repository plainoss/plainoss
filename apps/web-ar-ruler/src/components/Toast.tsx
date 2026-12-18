import React from "react";
import { CheckCircle2, AlertTriangle, Info, X } from "lucide-react";

export interface ToastAction {
  label: string;
  onClick: () => void;
}

export interface ToastMessage {
  id: string;
  text: string;
  type?: "info" | "success" | "warning";
  action?: ToastAction;
}

interface ToastProps {
  toasts: ToastMessage[];
  onDismiss: (id: string) => void;
}

export const ToastContainer: React.FC<ToastProps> = ({ toasts, onDismiss }) => {
  const latestPolite = [...toasts]
    .reverse()
    .find((t) => (t.type ?? "info") !== "warning");
  const latestAssertive = [...toasts]
    .reverse()
    .find((t) => t.type === "warning");

  const politeAnnouncement = latestPolite
    ? latestPolite.action
      ? `${latestPolite.text}. ${latestPolite.action.label} available`
      : latestPolite.text
    : "";
  const assertiveAnnouncement = latestAssertive ? latestAssertive.text : "";

  return (
    <div className="toast-container" role="region" aria-label="Notifications">
      <div className="sr-only" aria-live="polite" aria-atomic="true">
        {politeAnnouncement}
      </div>
      <div className="sr-only" aria-live="assertive" aria-atomic="true">
        {assertiveAnnouncement}
      </div>
      {toasts.map((t) => {
        const toastType = t.type || "info";
        const Icon =
          toastType === "success"
            ? CheckCircle2
            : toastType === "warning"
              ? AlertTriangle
              : Info;

        return (
          <div key={t.id} className={`toast toast-${toastType}`}>
            <span className="toast-icon" aria-hidden="true">
              <Icon size={16} />
            </span>
            <span className="toast-text">{t.text}</span>
            {t.action && (
              <button
                type="button"
                className="toast-action-btn"
                onClick={t.action.onClick}
              >
                {t.action.label}
              </button>
            )}
            <button
              type="button"
              className="toast-dismiss-btn"
              onClick={() => onDismiss(t.id)}
              aria-label={`Dismiss notification: ${t.text}`}
            >
              <X size={16} aria-hidden="true" />
            </button>
          </div>
        );
      })}
    </div>
  );
};
