// Dialogs and side drawers on the native <dialog> element: showModal() gives a real modal (focus kept inside,
// background inert, Escape to close) without a library. Focus returns to the control that opened it.
import { useEffect, useId, useRef, type FormEvent, type ReactNode } from "react";
import { IconButton } from "./components";
import { IconX } from "./icons";

export function Dialog({
  open,
  onClose,
  title,
  description,
  children,
  footer,
  onSubmit,
  variant = "dialog",
  wide,
  busy = false,
}: {
  open: boolean;
  onClose: () => void;
  title: string;
  description?: ReactNode | undefined;
  children: ReactNode;
  footer?: ReactNode | undefined;
  /** When given, the body and footer are a form and the footer's submit button submits it. */
  onSubmit?: ((event: FormEvent<HTMLFormElement>) => unknown) | undefined;
  variant?: "dialog" | "drawer" | undefined;
  wide?: boolean | undefined;
  /** While a request runs, closing is refused so its result is not lost. */
  busy?: boolean | undefined;
}) {
  const ref = useRef<HTMLDialogElement>(null);
  const titleId = useId();
  const descriptionId = useId();
  const opener = useRef<Element | null>(null);

  useEffect(() => {
    const dialog = ref.current;
    if (!dialog) return;
    if (open && !dialog.open) {
      opener.current = document.activeElement;
      dialog.showModal();
    } else if (!open && dialog.open) {
      dialog.close();
      if (opener.current instanceof HTMLElement && opener.current.isConnected) opener.current.focus();
    }
  }, [open]);

  // Many dialogs are unmounted rather than closed when they finish: give focus back to their opener then too.
  useEffect(() => {
    const dialog = ref.current;
    return () => {
      if (dialog?.open) {
        dialog.close();
        const back = opener.current;
        if (back instanceof HTMLElement) queueMicrotask(() => back.isConnected && back.focus());
      }
    };
  }, []);

  const body = (
    <>
      <div className="dialog-header">
        <div>
          <h2 id={titleId}>{title}</h2>
          {description && <p id={descriptionId}>{description}</p>}
        </div>
        <IconButton label="Close" onClick={onClose} disabled={busy}>
          <IconX />
        </IconButton>
      </div>
      <div className="dialog-body">{children}</div>
      {footer && <div className="dialog-footer">{footer}</div>}
    </>
  );

  return (
    <dialog
      ref={ref}
      className={["dialog", variant === "drawer" && "drawer", wide && "wide"].filter(Boolean).join(" ")}
      aria-labelledby={titleId}
      aria-describedby={description ? descriptionId : undefined}
      onCancel={(e) => {
        e.preventDefault();
        if (!busy) onClose();
      }}
      onClick={(e) => {
        // A click on the backdrop lands on the dialog element itself.
        if (e.target === ref.current && !busy) onClose();
      }}
    >
      {open &&
        (onSubmit ? (
          <form
            noValidate
            onSubmit={(e) => {
              e.preventDefault();
              onSubmit(e);
            }}
          >
            {body}
          </form>
        ) : (
          body
        ))}
    </dialog>
  );
}
