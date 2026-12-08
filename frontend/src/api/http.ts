// The one place the app talks HTTP. Every call goes to the same origin under /api/v1, through the Pages Function in
// production and through Vite's proxy in development, so the session cookie is first-party and never visible to
// JavaScript. What this layer adds on top of fetch:
//
// - the CSRF token: read from the __Host-XSRF-TOKEN cookie (fetched first if missing) and sent as X-XSRF-TOKEN on
//   every write; if the server says it is stale, fetch a new one and send the write once more (the server refused
//   the first attempt before doing anything, so this cannot apply a change twice);
// - Idempotency-Key on the writes that take one, passed in by the caller so that a manual retry reuses it;
// - one error type, ApiError, for problems, timeouts, network failures and a sleeping server;
// - a timeout a little longer than the proxy's own (90 s), so the proxy's answer normally arrives first;
// - a "slow request" signal for the banner that explains a cold start.
import { trackRequest } from "./slowRequests";

export interface RequestOptions {
  signal?: AbortSignal;
  /** Defaults to 95 s. */
  timeoutMs?: number;
}

export interface RequestInit {
  method: "GET" | "POST" | "PUT" | "DELETE";
  path: string;
  query?: Record<string, string | number | boolean | null | undefined> | undefined;
  body?: unknown;
  idempotencyKey?: string;
}

export type ApiErrorKind =
  /** The API answered with a problem (4xx/5xx with a code). */
  | "problem"
  /** The server is asleep, starting or unreachable through the proxy (502/503/504), or the network failed. */
  | "unavailable"
  /** No answer within the timeout. */
  | "timeout";

export interface FieldError {
  field: string;
  message: string;
}

export class ApiError extends Error {
  readonly kind: ApiErrorKind;
  readonly status: number;
  readonly code: string;
  readonly detail: string;
  readonly requestId: string | undefined;
  readonly fieldErrors: FieldError[];
  readonly retryAfterSeconds: number | undefined;

  constructor(init: {
    kind: ApiErrorKind;
    status: number;
    code: string;
    detail: string;
    requestId?: string | undefined;
    fieldErrors?: FieldError[];
    retryAfterSeconds?: number | undefined;
  }) {
    super(init.detail);
    this.name = "ApiError";
    this.kind = init.kind;
    this.status = init.status;
    this.code = init.code;
    this.detail = init.detail;
    this.requestId = init.requestId;
    this.fieldErrors = init.fieldErrors ?? [];
    this.retryAfterSeconds = init.retryAfterSeconds;
  }

  /** A write may or may not have reached the server: the caller should offer a retry with the same key. */
  get outcomeUnknown(): boolean {
    return this.kind === "timeout" || (this.kind === "unavailable" && this.code !== "STORAGE_UNAVAILABLE");
  }
}

export const CSRF_COOKIE = "__Host-XSRF-TOKEN";
/** The name the API uses on a plain-HTTP local run, where a __Host- cookie cannot be set. */
const LOCAL_CSRF_COOKIE = "XSRF-TOKEN";

export function csrfToken(): string | undefined {
  return readCookie(CSRF_COOKIE) ?? readCookie(LOCAL_CSRF_COOKIE);
}
const DEFAULT_TIMEOUT_MS = 95_000;

type SessionListener = (code: string) => void;
const sessionListeners = new Set<SessionListener>();

/** Called when the server says the session is gone (expired, signed out elsewhere, demo reset). */
export function onSessionEnded(listener: SessionListener): () => void {
  sessionListeners.add(listener);
  return () => sessionListeners.delete(listener);
}

export function readCookie(name: string, cookies: string = document.cookie): string | undefined {
  for (const part of cookies.split(";")) {
    const index = part.indexOf("=");
    if (index > 0 && part.slice(0, index).trim() === name) return decodeURIComponent(part.slice(index + 1).trim());
  }
  return undefined;
}

let csrfInFlight: Promise<void> | null = null;

/** Asks the server for a CSRF cookie. Concurrent callers share one request. */
export function refreshCsrfToken(): Promise<void> {
  csrfInFlight ??= send({ method: "GET", path: "/api/v1/auth/csrf" }, {}, false)
    .then(() => undefined)
    .finally(() => {
      csrfInFlight = null;
    });
  return csrfInFlight;
}

export async function request<T>(init: RequestInit, options: RequestOptions = {}): Promise<T> {
  const response = await send(init, options, true);
  if (response.status === 204) return undefined as T;
  const type = response.headers.get("content-type") ?? "";
  if (!type.includes("json")) return (await response.text()) as T;
  return (await response.json()) as T;
}

/** Downloads a file (a report export) and returns it with the server's file name. */
export async function download(
  path: string,
  query: RequestInit["query"],
  options: RequestOptions = {},
): Promise<{ blob: Blob; fileName: string }> {
  const response = await send({ method: "GET", path, query }, options, true);
  const disposition = response.headers.get("content-disposition") ?? "";
  const match = /filename\*?=(?:UTF-8'')?"?([^";]+)"?/i.exec(disposition);
  return { blob: await response.blob(), fileName: match ? decodeURIComponent(match[1]!) : "report" };
}

async function send(init: RequestInit, options: RequestOptions, allowCsrfRetry: boolean): Promise<Response> {
  const unsafe = init.method !== "GET";
  if (unsafe && csrfToken() === undefined) await refreshCsrfToken();

  const response = await fetchOnce(init, options);
  if (response.ok) return response;

  const error = await toApiError(response);
  if (allowCsrfRetry && unsafe && error.code === "CSRF_TOKEN_INVALID") {
    await refreshCsrfToken();
    return send(init, options, false);
  }
  if (
    error.status === 401 &&
    (error.code === "SESSION_EXPIRED" || error.code === "AUTHENTICATION_REQUIRED") &&
    init.path !== "/api/v1/auth/me" &&
    init.path !== "/api/v1/auth/session" &&
    init.path !== "/api/v1/auth/login" &&
    init.path !== "/api/v1/auth/logout"
  ) {
    sessionListeners.forEach((listener) => listener(error.code));
  }
  throw error;
}

async function fetchOnce(init: RequestInit, options: RequestOptions): Promise<Response> {
  const headers = new Headers({ Accept: "application/json" });
  if (init.body !== undefined) headers.set("Content-Type", "application/json");
  if (init.method !== "GET") {
    const token = csrfToken();
    if (token !== undefined) headers.set("X-XSRF-TOKEN", token);
  }
  if (init.idempotencyKey !== undefined) headers.set("Idempotency-Key", init.idempotencyKey);

  const timeout = AbortSignal.timeout(options.timeoutMs ?? DEFAULT_TIMEOUT_MS);
  const signal = options.signal ? AbortSignal.any([options.signal, timeout]) : timeout;
  const done = trackRequest();
  try {
    return await fetch(url(init.path, init.query), {
      method: init.method,
      headers,
      credentials: "same-origin",
      cache: "no-store",
      redirect: "error",
      signal,
      ...(init.body !== undefined ? { body: JSON.stringify(init.body) } : {}),
    });
  } catch (cause) {
    if (options.signal?.aborted) throw cause; // the caller gave up (navigation, unmount): not an error to show
    if (timeout.aborted) {
      throw new ApiError({
        kind: "timeout",
        status: 0,
        code: "CLIENT_TIMEOUT",
        detail: "The server did not answer in time.",
      });
    }
    throw new ApiError({
      kind: "unavailable",
      status: 0,
      code: "NETWORK_ERROR",
      detail: "The server could not be reached. Check your connection.",
    });
  } finally {
    done();
  }
}

function url(path: string, query: RequestInit["query"]): string {
  const params = new URLSearchParams();
  for (const [key, value] of Object.entries(query ?? {})) {
    if (value !== undefined && value !== null && value !== "") params.set(key, String(value));
  }
  const search = params.toString();
  return search ? `${path}?${search}` : path;
}

async function toApiError(response: Response): Promise<ApiError> {
  const requestId = response.headers.get("x-request-id") ?? undefined;
  const retryAfter = Number(response.headers.get("retry-after"));
  let body: Record<string, unknown> = {};
  try {
    const type = response.headers.get("content-type") ?? "";
    if (type.includes("json")) body = (await response.json()) as Record<string, unknown>;
  } catch {
    // an unreadable body is treated like an empty one
  }
  const status = response.status;
  const code = typeof body.code === "string" ? body.code : fallbackCode(status);
  const unavailable = status === 502 || status === 504 || (status === 503 && code !== "PROXY_NOT_CONFIGURED");
  return new ApiError({
    kind: unavailable ? "unavailable" : "problem",
    status,
    code,
    detail: typeof body.detail === "string" ? body.detail : "Something went wrong.",
    requestId: typeof body.requestId === "string" ? body.requestId : requestId,
    fieldErrors: Array.isArray(body.errors) ? (body.errors as FieldError[]) : [],
    retryAfterSeconds: Number.isFinite(retryAfter) && retryAfter > 0 ? retryAfter : undefined,
  });
}

function fallbackCode(status: number): string {
  if (status === 502) return "UPSTREAM_UNAVAILABLE";
  if (status === 504) return "UPSTREAM_TIMEOUT";
  if (status === 503) return "SERVICE_UNAVAILABLE";
  if (status === 404) return "NOT_FOUND";
  return "HTTP_" + status;
}

/** A fresh idempotency key. Keep it for as long as the user is retrying the same action. */
export function newIdempotencyKey(): string {
  return crypto.randomUUID();
}
