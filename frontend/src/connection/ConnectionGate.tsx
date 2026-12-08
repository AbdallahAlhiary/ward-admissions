// The first thing the app does: ask GET /api/v1/health whether the API is ready. On the free hosting plan the API
// sleeps after a quiet period and the first request wakes it, which takes up to about a minute. So the gate says
// "starting" while it waits (with the real elapsed time, no invented progress), keeps asking every few seconds,
// and only calls it a failure after two minutes or on an answer that is not about waking up. It never pings the
// server once the app is running: there is no keep-alive.
import { useCallback, useEffect, useRef, useState, type ReactNode } from "react";
import { api } from "../api/generated";
import { ApiError } from "../api/http";
import { Button } from "../ui/components";
import { IconAlert, IconRefresh } from "../ui/icons";

export type GateState = "checking" | "starting" | "ready" | "failed";

/** Seconds before "checking" becomes "starting": a warm server answers in well under a second. */
const QUIET_MS = 2500;
const GIVE_UP_MS = 120_000;
const POLL_MS = 4000;

export function useServerReadiness(): { state: GateState; elapsed: number; detail: string; retry: () => void } {
  const [state, setState] = useState<GateState>("checking");
  const [detail, setDetail] = useState("");
  const [started, setStarted] = useState(() => Date.now());
  const [now, setNow] = useState(() => Date.now());
  const attempt = useRef(0);

  const retry = useCallback(() => {
    attempt.current += 1;
    setStarted(Date.now());
    setState("checking");
    setDetail("");
  }, []);

  useEffect(() => {
    if (state === "ready" || state === "failed") return;
    const controller = new AbortController();
    let timer: ReturnType<typeof setTimeout> | undefined;
    const quiet = setTimeout(() => setState((s) => (s === "checking" ? "starting" : s)), QUIET_MS);
    const tick = setInterval(() => setNow(Date.now()), 1000);

    const ask = async () => {
      try {
        const health = await api.readiness({ signal: controller.signal, timeoutMs: 95_000 });
        if (health.status === "UP") {
          setState("ready");
          return;
        }
      } catch (error) {
        if (controller.signal.aborted) return;
        const waking = error instanceof ApiError && (error.kind === "unavailable" || error.kind === "timeout");
        if (!waking) {
          setDetail(error instanceof ApiError ? error.detail : "Unexpected answer from the server.");
          setState("failed");
          return;
        }
        setState("starting");
      }
      if (Date.now() - started > GIVE_UP_MS) {
        setDetail("The server has not come up after two minutes.");
        setState("failed");
        return;
      }
      timer = setTimeout(() => void ask(), POLL_MS);
    };
    void ask();
    return () => {
      controller.abort();
      clearTimeout(quiet);
      clearInterval(tick);
      if (timer) clearTimeout(timer);
    };
    // attempt.current changes with `started`, which restarts the loop
  }, [started, state === "ready" || state === "failed"]); // eslint-disable-line react-hooks/exhaustive-deps

  return { state, elapsed: Math.max(0, Math.round((now - started) / 1000)), detail, retry };
}

export function ConnectionGate({ children }: { children: ReactNode }) {
  const { state, elapsed, detail, retry } = useServerReadiness();
  if (state === "ready") return <>{children}</>;
  return (
    <main className="gate">
      <div className="gate-card" role="status" aria-live="polite">
        <div className="row">
          <span className="brand-mark" aria-hidden="true">
            WA
          </span>
          <strong>Ward Admissions</strong>
        </div>
        {state === "checking" && (
          <div className="row">
            <span className="spinner" aria-hidden="true" />
            <span>Connecting to the server…</span>
          </div>
        )}
        {state === "starting" && (
          <>
            <div className="row">
              <span className="spinner" aria-hidden="true" />
              <h1 style={{ fontSize: "var(--text-md)" }}>Starting the server</h1>
            </div>
            <p className="muted">
              This demo runs on a free hosting plan that pauses the server when nobody is using it. Waking it up
              usually takes under a minute. The page will continue by itself as soon as the server answers.
            </p>
            <p className="subtle tabular">Waiting for {elapsed} s</p>
          </>
        )}
        {state === "failed" && (
          <>
            <div className="row" style={{ color: "var(--danger)" }}>
              <IconAlert />
              <h1 style={{ fontSize: "var(--text-md)" }}>The server is not available</h1>
            </div>
            <p className="muted">{detail} Nothing has been lost; try again in a little while.</p>
            <div>
              <Button variant="primary" icon={<IconRefresh size={16} />} onClick={retry}>
                Try again
              </Button>
            </div>
          </>
        )}
      </div>
    </main>
  );
}
