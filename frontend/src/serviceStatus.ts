export type ServiceStatus = "checking" | "up" | "starting" | "unavailable";

/**
 * Asks the API whether it is ready. On the free hosting tier the server sleeps
 * when idle, so the first request can take up to about a minute; the caller
 * keeps polling and shows that the server is starting rather than an error.
 */
export async function fetchServiceStatus(
  fetchImpl: typeof fetch = fetch,
  signal?: AbortSignal,
): Promise<ServiceStatus> {
  try {
    const response = await fetchImpl("/actuator/health/readiness", {
      headers: { Accept: "application/json" },
      ...(signal ? { signal } : {}),
    });
    if (response.ok) return "up";
    // 502-504 come from the hosting proxy while the instance boots.
    if (response.status >= 502 && response.status <= 504) return "starting";
    return "unavailable";
  } catch (error) {
    if (error instanceof DOMException && error.name === "AbortError") throw error;
    return "unavailable";
  }
}
