// Counts requests that have been waiting for longer than SLOW_AFTER_MS, so the shell can say "waiting for the server"
// with the real elapsed time instead of leaving a spinner that looks stuck. Nothing here estimates progress.
export const SLOW_AFTER_MS = 4000;

type Listener = () => void;
const listeners = new Set<Listener>();
const slowSince = new Map<number, number>();
let next = 0;

export function trackRequest(): () => void {
  const id = next++;
  const started = Date.now();
  const timer = setTimeout(() => {
    slowSince.set(id, started);
    emit();
  }, SLOW_AFTER_MS);
  return () => {
    clearTimeout(timer);
    if (slowSince.delete(id)) emit();
  };
}

/** The start time of the oldest request still waiting after SLOW_AFTER_MS, or null if none. */
export function oldestSlowRequest(): number | null {
  let oldest: number | null = null;
  for (const started of slowSince.values()) if (oldest === null || started < oldest) oldest = started;
  return oldest;
}

export function subscribeSlowRequests(listener: Listener): () => void {
  listeners.add(listener);
  return () => listeners.delete(listener);
}

function emit(): void {
  listeners.forEach((l) => l());
}
