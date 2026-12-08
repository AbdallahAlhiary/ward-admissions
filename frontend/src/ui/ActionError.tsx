import type { ReactNode } from "react";
import { describeError } from "../api/errors";
import { ApiError } from "../api/http";
import { Alert, Button } from "./components";

/** The error of a write, with the right next step: correct the form, reload, or retry safely. */
export function ActionError({
  error,
  onRetry,
  onReload,
  children,
}: {
  error: Error | null;
  onRetry?: () => void | undefined;
  onReload?: () => void | undefined;
  children?: ReactNode | undefined;
}) {
  if (!error) return null;
  const view = describeError(error);
  if (error instanceof ApiError && error.outcomeUnknown) {
    return (
      <Alert
        tone="warn"
        title="Not confirmed"
        action={
          onRetry && (
            <Button size="sm" variant="secondary" onClick={onRetry}>
              Retry safely
            </Button>
          )
        }
      >
        The server did not confirm whether this was saved ({view.title.toLowerCase()}). Retrying is safe: the same
        request is never applied twice.
      </Alert>
    );
  }
  const stale = error instanceof ApiError && error.code === "STALE_VERSION";
  return (
    <Alert
      tone="danger"
      title={view.title}
      action={
        stale && onReload ? (
          <Button size="sm" onClick={onReload}>
            Reload
          </Button>
        ) : undefined
      }
    >
      {error instanceof ApiError && error.code === "VALIDATION_FAILED" ? "Check the highlighted fields." : view.detail}
      {children}
      {view.requestId && error instanceof ApiError && error.status >= 500 && (
        <span className="subtle">
          {" "}
          Reference <span className="mono">{view.requestId}</span>
        </span>
      )}
    </Alert>
  );
}
