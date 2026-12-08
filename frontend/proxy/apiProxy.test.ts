// @vitest-environment node
import { describe, expect, it } from "vitest";
import { MAX_BODY_BYTES, proxy, type ProxyEnv } from "./apiProxy";

const SECRET = "s".repeat(16) + "-proxy-secret-for-tests";
const ENV: ProxyEnv = { API_ORIGIN: "https://api.example.test", PROXY_SHARED_SECRET: SECRET };
const SITE = "https://wards.example.pages.dev";

/** Records what the proxy sent upstream and answers with the given response. */
function upstream(response: () => Response = () => new Response("{}", { status: 200 })) {
  const sent: Request[] = [];
  const fetch = async (request: Request) => {
    sent.push(request);
    return response();
  };
  return { sent, fetch };
}

function call(path: string, init: RequestInit = {}, env: ProxyEnv = ENV, fetch = upstream().fetch) {
  return proxy(new Request(SITE + path, init), env, fetch);
}

describe("where requests may go", () => {
  it("forwards /api/v1 paths and the query string to the configured origin only", async () => {
    const api = upstream();
    await call("/api/v1/patients?q=lina%20haddad", {}, ENV, api.fetch);
    expect(api.sent[0]!.url).toBe("https://api.example.test/api/v1/patients?q=lina%20haddad");
  });

  it.each([
    "/api/v2/anything",
    "/api/v1/../../actuator/env",
    "/api/v1/%2e%2e/actuator",
    "/api/v1/patients%2F..%2Factuator",
    "/api//v1/patients",
    "/api/v1/@evil.example/x",
  ])("refuses %s without calling anything", async (path) => {
    const api = upstream();
    const response = await call(path, {}, ENV, api.fetch);
    expect(response.status).toBe(404);
    expect(api.sent).toHaveLength(0);
  });

  it("refuses to start forwarding without a usable configuration, and says nothing about it", async () => {
    for (const env of [
      {},
      { ...ENV, PROXY_SHARED_SECRET: "too-short" },
      { ...ENV, API_ORIGIN: "http://api.example.test" },
      { ...ENV, API_ORIGIN: "https://api.example.test/base" },
      { ...ENV, API_ORIGIN: "not a url" },
    ]) {
      const response = await call("/api/v1/auth/me", {}, env);
      expect(response.status).toBe(503);
      expect(await response.text()).not.toMatch(/api\.example|secret/i);
    }
  });

  it("only passes the methods the API uses", async () => {
    for (const method of ["OPTIONS", "PATCH", "PROPFIND"]) {
      const response = await call("/api/v1/auth/me", { method });
      expect(response.status).toBe(405);
      expect(response.headers.get("access-control-allow-origin")).toBeNull();
    }
  });
});

describe("what is forwarded", () => {
  it("sends an allow-list of headers, the secret, and the address Cloudflare saw", async () => {
    const api = upstream();
    await call(
      "/api/v1/patients",
      {
        method: "POST",
        body: "{}",
        headers: {
          "content-type": "application/json",
          "x-xsrf-token": "csrf",
          "idempotency-key": "6f1c2d1e-1111-4222-8333-944455556666",
          cookie: "__Host-WARDSESSION=abc; __Host-XSRF-TOKEN=csrf; _ga=tracking; other=1",
          "cf-connecting-ip": "203.0.113.7",
          "x-forwarded-for": "10.0.0.1",
          "x-real-ip": "10.0.0.2",
          "x-ward-client-ip": "10.0.0.3",
          "x-ward-proxy-auth": "guess",
          authorization: "Bearer stolen",
          origin: SITE,
          "sec-fetch-site": "same-origin",
        },
      },
      ENV,
      api.fetch,
    );
    const sent = api.sent[0]!;
    expect(Object.fromEntries(sent.headers)).toEqual({
      "content-type": "application/json",
      "x-xsrf-token": "csrf",
      "idempotency-key": "6f1c2d1e-1111-4222-8333-944455556666",
      cookie: "__Host-WARDSESSION=abc; __Host-XSRF-TOKEN=csrf",
      "x-ward-proxy-auth": SECRET,
      "x-ward-client-ip": "203.0.113.7",
    });
    expect(sent.redirect).toBe("manual");
  });

  it("refuses writes from another site before reading the body", async () => {
    for (const headers of [{ origin: "https://evil.example" }, { "sec-fetch-site": "cross-site" }, { "sec-fetch-site": "same-site" }]) {
      const api = upstream();
      const response = await call("/api/v1/auth/logout", { method: "POST", headers }, ENV, api.fetch);
      expect(response.status).toBe(403);
      expect(api.sent).toHaveLength(0);
    }
  });

  it("refuses bodies over 64 KiB, whether declared or not", async () => {
    const big = "x".repeat(MAX_BODY_BYTES + 1);
    const api = upstream();
    expect((await call("/api/v1/patients", { method: "POST", body: big }, ENV, api.fetch)).status).toBe(413);
    const stream = new ReadableStream({
      start(controller) {
        controller.enqueue(new TextEncoder().encode(big));
        controller.close();
      },
    });
    const chunked = await call("/api/v1/patients", { method: "POST", body: stream, duplex: "half" } as RequestInit, ENV, api.fetch);
    expect(chunked.status).toBe(413);
    expect(api.sent).toHaveLength(0);
  });
});

describe("what comes back", () => {
  it("passes the API's own cookies and safe headers, and marks everything uncacheable", async () => {
    const headers = new Headers({
      "content-type": "application/json",
      "x-request-id": "req-12345678",
      server: "uvicorn-or-whatever",
      "x-render-origin-server": "internal",
      "access-control-allow-origin": "*",
      "cache-control": "max-age=3600",
    });
    headers.append("set-cookie", "__Host-WARDSESSION=new; Path=/; Secure; HttpOnly; SameSite=Lax");
    headers.append("set-cookie", "__Host-XSRF-TOKEN=t; Path=/; Secure; SameSite=Strict");
    headers.append("set-cookie", "__Host-WARDSESSION=evil; Path=/; Domain=pages.dev; Secure");
    headers.append("set-cookie", "tracker=1; Path=/");
    const api = upstream(() => new Response('{"ok":true}', { status: 200, headers }));
    const response = await call("/api/v1/auth/login", { method: "POST", body: "{}" }, ENV, api.fetch);

    expect(response.headers.getSetCookie()).toEqual([
      "__Host-WARDSESSION=new; Path=/; Secure; HttpOnly; SameSite=Lax",
      "__Host-XSRF-TOKEN=t; Path=/; Secure; SameSite=Strict",
    ]);
    expect(response.headers.get("cache-control")).toBe("no-store");
    expect(response.headers.get("x-request-id")).toBe("req-12345678");
    expect(response.headers.get("server")).toBeNull();
    expect(response.headers.get("x-render-origin-server")).toBeNull();
    expect(response.headers.get("access-control-allow-origin")).toBeNull();
    expect(await response.json()).toEqual({ ok: true });
  });

  it("never follows or passes on a redirect", async () => {
    const api = upstream(() => new Response(null, { status: 302, headers: { location: "https://evil.example/" } }));
    const response = await call("/api/v1/auth/me", {}, ENV, api.fetch);
    expect(response.status).toBe(502);
    expect(response.headers.get("location")).toBeNull();
  });

  it("keeps a Location only for a created API resource", async () => {
    const created = upstream(() => new Response("{}", { status: 201, headers: { location: "/api/v1/patients/42" } }));
    expect((await call("/api/v1/patients", { method: "POST", body: "{}" }, ENV, created.fetch)).headers.get("location")).toBe(
      "/api/v1/patients/42",
    );
    const odd = upstream(() => new Response("{}", { status: 201, headers: { location: "https://evil.example/x" } }));
    expect((await call("/api/v1/patients", { method: "POST", body: "{}" }, ENV, odd.fetch)).headers.get("location")).toBeNull();
  });

  it("explains an unreachable or slow API without naming it", async () => {
    const down = await call("/api/v1/auth/me", {}, ENV, async () => {
      throw new TypeError("connect ECONNREFUSED api.example.test");
    });
    expect(down.status).toBe(502);
    expect(down.headers.get("retry-after")).toBe("5");
    expect(await down.text()).not.toContain("api.example");

    const slow = await call("/api/v1/auth/me", {}, ENV, async () => {
      throw new DOMException("timed out", "TimeoutError");
    });
    expect(slow.status).toBe(504);
    expect((await slow.json()).code).toBe("UPSTREAM_TIMEOUT");
  });
});
