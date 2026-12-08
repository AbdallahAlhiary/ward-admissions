// Loading, error and empty states for a query, in one component, so every screen handles them the same way:
// a skeleton while loading, the error with a retry button and the request reference when it fails, and the data
// (possibly stale, with a quiet note) otherwise.
import type { UseQueryResult } from "@tanstack/react-query";
import type { ReactNode } from "react";
import { describeError, isProblem } from "../api/errors";
import { Button, EmptyState, LoadingBlock } from "./components";
import { IconAlert, IconRefresh, IconShield } from "./icons";

export function QueryState<T>({
  query,
  children,
  loadingLabel,
  rows,
  compact,
}: {
  query: UseQueryResult<T, Error>;
  children: (data: T) => ReactNode;
  loadingLabel?: string | undefined;
  rows?: number | undefined;
  compact?: boolean | undefined;
}) {
  if (query.isPending) return <LoadingBlock label={loadingLabel} rows={rows} />;
  if (query.isError && query.data === undefined) {
    return <ErrorState error={query.error} onRetry={() => void query.refetch()} retrying={query.isFetching} compact={compact} />;
  }
  return (
    <>
      {query.isError && query.data !== undefined && (
        <p className="subtle" role="status" style={{ padding: "var(--space-2) var(--space-5) 0" }}>
          Showing the last loaded data: refreshing failed. <button className="btn btn-ghost btn-sm" onClick={() => void query.refetch()}>Retry</button>
        </p>
      )}
      {children(query.data as T)}
    </>
  );
}

export function ErrorState({
  error,
  onRetry,
  retrying,
  compact,
}: {
  error: unknown;
  onRetry?: () => void | undefined;
  retrying?: boolean | undefined;
  compact?: boolean | undefined;
}) {
  const view = describeError(error);
  const denied = isProblem(error, "ACCESS_DENIED");
  return (
    <div role="alert">
      <EmptyState
        compact={compact}
        icon={denied ? <IconShield /> : <IconAlert />}
        title={view.title}
        action={
          onRetry && !denied ? (
            <Button icon={<IconRefresh size={16} />} onClick={onRetry} busy={retrying}>
              Try again
            </Button>
          ) : undefined
        }
      >
        {denied ? "Your role or ward does not include this record. Access is checked by the server on every request." : view.detail}
        {view.requestId && (
          <>
            <br />
            <span className="subtle">
              Reference <span className="mono">{view.requestId}</span>
            </span>
          </>
        )}
      </EmptyState>
    </div>
  );
}
