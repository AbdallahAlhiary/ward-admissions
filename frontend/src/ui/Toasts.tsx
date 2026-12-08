// Short confirmations after an action the server has accepted. Only shown from a mutation's onSuccess, so a toast
// always reports something that really happened. Announced politely to screen readers.
import { createContext, useCallback, useContext, useMemo, useRef, useState, type ReactNode } from "react";
import { IconButton } from "./components";
import { IconAlert, IconCheck, IconX } from "./icons";

interface Toast {
  id: number;
  tone: "ok" | "danger";
  text: ReactNode;
}

const ToastContext = createContext<((text: ReactNode, tone?: "ok" | "danger") => void) | null>(null);

export function ToastProvider({ children }: { children: ReactNode }) {
  const [toasts, setToasts] = useState<Toast[]>([]);
  const next = useRef(0);

  const dismiss = useCallback((id: number) => setToasts((all) => all.filter((t) => t.id !== id)), []);
  const show = useCallback(
    (text: ReactNode, tone: "ok" | "danger" = "ok") => {
      const id = next.current++;
      setToasts((all) => [...all.slice(-2), { id, tone, text }]);
      setTimeout(() => dismiss(id), tone === "ok" ? 6000 : 10000);
    },
    [dismiss],
  );
  const value = useMemo(() => show, [show]);

  return (
    <ToastContext.Provider value={value}>
      {children}
      <div className="toasts" role="status" aria-live="polite">
        {toasts.map((t) => (
          <div key={t.id} className="toast" data-tone={t.tone}>
            {t.tone === "ok" ? <IconCheck /> : <IconAlert />}
            <div className="toast-body">{t.text}</div>
            <IconButton label="Dismiss" className="btn-sm" onClick={() => dismiss(t.id)}>
              <IconX size={14} />
            </IconButton>
          </div>
        ))}
      </div>
    </ToastContext.Provider>
  );
}

export function useToast(): (text: ReactNode, tone?: "ok" | "danger") => void {
  const show = useContext(ToastContext);
  if (!show) throw new Error("useToast outside ToastProvider");
  return show;
}
