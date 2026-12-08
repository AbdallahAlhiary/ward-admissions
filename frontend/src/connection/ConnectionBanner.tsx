// While the app is in use: a banner when a request has been waiting for more than a few seconds (the server may
// have gone to sleep since the page loaded) or when the browser reports that it is offline.
import { useEffect, useState, useSyncExternalStore } from "react";
import { oldestSlowRequest, subscribeSlowRequests } from "../api/slowRequests";
import { IconClock, IconWifiOff } from "../ui/icons";

export function ConnectionBanner() {
  const slowSince = useSyncExternalStore(subscribeSlowRequests, oldestSlowRequest, () => null);
  const online = useSyncExternalStore(
    (notify) => {
      window.addEventListener("online", notify);
      window.addEventListener("offline", notify);
      return () => {
        window.removeEventListener("online", notify);
        window.removeEventListener("offline", notify);
      };
    },
    () => navigator.onLine,
    () => true,
  );
  const [now, setNow] = useState(() => Date.now());
  useEffect(() => {
    if (slowSince === null) return;
    const t = setInterval(() => setNow(Date.now()), 1000);
    return () => clearInterval(t);
  }, [slowSince]);

  if (!online) {
    return (
      <div className="connection" data-tone="danger" role="status">
        <IconWifiOff size={16} />
        <span>
          <strong>You are offline.</strong> What is on screen may be out of date, and changes cannot be saved until
          the connection returns.
        </span>
      </div>
    );
  }
  if (slowSince === null) return null;
  const seconds = Math.max(0, Math.round((now - slowSince) / 1000));
  return (
    <div className="connection" role="status">
      <span className="spinner" aria-hidden="true" />
      <IconClock size={16} />
      <span>
        <strong>Waiting for the server ({seconds} s).</strong> After a quiet period it can take up to a minute to
        wake up. Nothing is lost; the request continues.
      </span>
    </div>
  );
}
