import { useEffect, useState } from "react";
import { fetchServiceStatus, type ServiceStatus } from "./serviceStatus";

const STATUS_TEXT: Record<ServiceStatus, string> = {
  checking: "Checking the server…",
  up: "Server ready",
  starting: "Starting the server. This can take up to a minute after a quiet period.",
  unavailable: "The server cannot be reached right now.",
};

export function App() {
  const [status, setStatus] = useState<ServiceStatus>("checking");

  useEffect(() => {
    const controller = new AbortController();
    let timer: ReturnType<typeof setTimeout> | undefined;

    const poll = async () => {
      try {
        const next = await fetchServiceStatus(fetch, controller.signal);
        setStatus(next);
        if (next !== "up") timer = setTimeout(poll, 5000);
      } catch {
        // aborted on unmount
      }
    };
    void poll();

    return () => {
      controller.abort();
      if (timer) clearTimeout(timer);
    };
  }, []);

  return (
    <main className="shell">
      <p className="demo-notice">
        Portfolio demonstration with fictional data. Not for clinical use.
      </p>
      <h1>Ward Admissions</h1>
      <p className="lead">Admissions, bed management and ward procedures.</p>
      <p className={`status status-${status}`} role="status" aria-live="polite">
        {STATUS_TEXT[status]}
      </p>
    </main>
  );
}
