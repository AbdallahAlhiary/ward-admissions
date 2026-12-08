/**
 * The same-origin API proxy that runs as a Cloudflare Pages Function on /api/*. The browser only ever talks to the
 * Pages host, so the session cookie is first-party and host-only (`__Host-`), and the API on Render is reached
 * server-to-server with a shared secret it requires on every request (see ProxyGateFilter in the backend).
 *
 * What it guarantees, each covered by apiProxy.test.ts:
 * - It only ever calls the one configured API origin, and only paths under /api/v1/: not an open proxy.
 * - It forwards an allow-list of request headers and nothing else; forwarding headers sent by the browser
 *   (X-Forwarded-For, X-Real-IP, X-Ward-*) are dropped, and the client address comes from CF-Connecting-IP,
 *   which Cloudflare sets itself.
 * - Only the API's own cookies are forwarded, and a Set-Cookie with a Domain attribute is dropped.
 * - Upstream redirects are never followed or passed on.
 * - Responses are never cached, carry no CORS headers, and errors never reveal the upstream address or the secret.
 *
 * This file is plain TypeScript with no Cloudflare imports, so it is unit-tested with an ordinary fetch stub.
 */

export interface ProxyEnv {
  /** For example https://ward-admissions-api.onrender.com, with no path. */
  API_ORIGIN?: string;
  /** The same value as the backend's PROXY_SHARED_SECRET; at least 32 characters. Set as a Pages secret. */
  PROXY_SHARED_SECRET?: string;
}

export type Fetch = (input: Request) => Promise<Response>;

export const MAX_BODY_BYTES = 64 * 1024;
export const UPSTREAM_TIMEOUT_MS = 90_000; // a free Render service can take most of a minute to wake

const METHODS = new Set(["GET", "HEAD", "POST", "PUT", "DELETE"]);
const BODY_METHODS = new Set(["POST", "PUT", "DELETE"]);
const REQUEST_HEADERS = ["accept", "content-type", "idempotency-key", "x-xsrf-token", "x-request-id"];
const RESPONSE_HEADERS = ["content-type", "content-disposition", "retry-after", "x-request-id"];
const API_COOKIES = new Set(["__Host-WARDSESSION", "__Host-XSRF-TOKEN"]);
const PATH = /^\/api\/v1(\/[A-Za-z0-9._~\-]+)*\/?$/;
const IP_LITERAL = /^[0-9A-Fa-f:.]{2,45}$/;

export async function proxy(request: Request, env: ProxyEnv, fetchUpstream: Fetch = fetch): Promise<Response> {
  const origin = apiOrigin(env);
  const secret = env.PROXY_SHARED_SECRET ?? "";
  if (origin === null || secret.length < 32) {
    return problem(503, "PROXY_NOT_CONFIGURED", "The service is not available.");
  }
  if (!METHODS.has(request.method)) {
    return problem(405, "METHOD_NOT_ALLOWED", "This method is not supported.", { Allow: [...METHODS].join(", ") });
  }

  const url = new URL(request.url);
  // Checked on the raw path, before any decoding: no dot segments, no encoded slashes, no doubled slashes.
  if (!PATH.test(url.pathname) || url.pathname.split("/").some((s) => s === "." || s === "..")) {
    return problem(404, "NOT_FOUND", "No such API resource.");
  }

  if (BODY_METHODS.has(request.method) && crossSite(request, url)) {
    return problem(403, "CROSS_SITE_REQUEST", "Requests must come from this site.");
  }

  let body: ArrayBuffer | undefined;
  if (BODY_METHODS.has(request.method)) {
    const declared = Number(request.headers.get("content-length") ?? "0");
    if (declared > MAX_BODY_BYTES) {
      return problem(413, "PAYLOAD_TOO_LARGE", "The request body is too large.");
    }
    body = await request.arrayBuffer();
    if (body.byteLength > MAX_BODY_BYTES) {
      return problem(413, "PAYLOAD_TOO_LARGE", "The request body is too large.");
    }
  }

  const target = new URL(url.pathname + url.search, origin);
  if (target.origin !== origin) {
    return problem(404, "NOT_FOUND", "No such API resource."); // unreachable with the path check; kept on purpose
  }

  const headers = new Headers();
  for (const name of REQUEST_HEADERS) {
    const value = request.headers.get(name);
    if (value !== null) headers.set(name, value);
  }
  const cookies = apiCookies(request.headers.get("cookie"));
  if (cookies) headers.set("cookie", cookies);
  headers.set("x-ward-proxy-auth", secret);
  const client = request.headers.get("cf-connecting-ip");
  if (client !== null && IP_LITERAL.test(client)) headers.set("x-ward-client-ip", client);

  let upstream: Response;
  try {
    upstream = await fetchUpstream(
      new Request(target, {
        method: request.method,
        headers,
        ...(body !== undefined ? { body } : {}),
        redirect: "manual",
        signal: AbortSignal.timeout(UPSTREAM_TIMEOUT_MS),
      }),
    );
  } catch (error) {
    const timedOut = error instanceof DOMException && error.name === "TimeoutError";
    return timedOut
      ? problem(504, "UPSTREAM_TIMEOUT", "The service took too long to answer. Try again.", { "Retry-After": "5" })
      : problem(502, "UPSTREAM_UNAVAILABLE", "The service could not be reached. Try again.", { "Retry-After": "5" });
  }

  if (upstream.status >= 300 && upstream.status < 400) {
    return problem(502, "UPSTREAM_REDIRECT", "The service gave an unexpected answer.");
  }

  const out = new Headers(SECURITY_HEADERS);
  for (const name of RESPONSE_HEADERS) {
    const value = upstream.headers.get(name);
    if (value !== null) out.set(name, value);
  }
  const location = upstream.headers.get("location");
  if (upstream.status === 201 && location !== null && location.startsWith("/api/v1/")) {
    out.set("location", location);
  }
  for (const cookie of upstream.headers.getSetCookie()) {
    if (safeSetCookie(cookie)) out.append("set-cookie", cookie);
  }
  return new Response(request.method === "HEAD" ? null : upstream.body, { status: upstream.status, headers: out });
}

const SECURITY_HEADERS: Record<string, string> = {
  "cache-control": "no-store",
  "x-content-type-options": "nosniff",
  "referrer-policy": "no-referrer",
  "content-security-policy": "default-src 'none'; frame-ancestors 'none'",
};

function apiOrigin(env: ProxyEnv): string | null {
  try {
    const url = new URL(env.API_ORIGIN ?? "");
    if (url.protocol !== "https:" && !(url.protocol === "http:" && isLoopback(url.hostname))) return null;
    if (url.pathname !== "/" || url.search || url.username || url.password) return null;
    return url.origin;
  } catch {
    return null;
  }
}

function isLoopback(host: string): boolean {
  return host === "localhost" || host === "127.0.0.1" || host === "[::1]";
}

/** A write must not come from another site: browsers send Sec-Fetch-Site, and Origin on every POST/PUT/DELETE. */
function crossSite(request: Request, url: URL): boolean {
  const site = request.headers.get("sec-fetch-site");
  if (site !== null && site !== "same-origin") return true;
  const origin = request.headers.get("origin");
  return origin !== null && origin !== url.origin;
}

function apiCookies(header: string | null): string {
  if (header === null) return "";
  return header
    .split(";")
    .map((part) => part.trim())
    .filter((part) => API_COOKIES.has(part.slice(0, part.indexOf("="))))
    .join("; ");
}

function safeSetCookie(cookie: string): boolean {
  const name = cookie.slice(0, cookie.indexOf("=")).trim();
  const attributes = cookie.toLowerCase().split(";").map((a) => a.trim());
  return API_COOKIES.has(name) && !attributes.some((a) => a.startsWith("domain="));
}

function problem(status: number, code: string, detail: string, extra: Record<string, string> = {}): Response {
  const body = JSON.stringify({ type: "about:blank", title: TITLES[status] ?? "Error", status, detail, code });
  return new Response(body, {
    status,
    headers: { ...SECURITY_HEADERS, "content-type": "application/problem+json", ...extra },
  });
}

const TITLES: Record<number, string> = {
  403: "Forbidden",
  404: "Not Found",
  405: "Method Not Allowed",
  413: "Content Too Large",
  502: "Bad Gateway",
  503: "Service Unavailable",
  504: "Gateway Timeout",
};
