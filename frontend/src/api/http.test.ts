import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { ApiError, onSessionEnded, request } from "./http";

type Call = { url: string; method: string; headers: Headers };

function problem(status: number, code: string, detail = "x") {
  return new Response(JSON.stringify({ status, code, detail, requestId: "req-1" }), {
    status,
    headers: { "content-type": "application/problem+json" },
  });
}

describe("request", () => {
  let calls: Call[];
  let replies: (() => Response | Promise<Response>)[];

  beforeEach(() => {
    calls = [];
    replies = [];
    document.cookie = "XSRF-TOKEN=old-token; path=/";
    vi.stubGlobal(
      "fetch",
      vi.fn(async (url: string, init: RequestInit) => {
        calls.push({ url, method: init.method ?? "GET", headers: new Headers(init.headers) });
        const next = replies.shift();
        if (!next) throw new Error("unexpected request " + url);
        return next();
      }),
    );
  });
  afterEach(() => {
    vi.unstubAllGlobals();
    document.cookie = "XSRF-TOKEN=; expires=Thu, 01 Jan 1970 00:00:00 GMT; path=/";
  });

  it("sends a write once more with a new token when the server says the CSRF token is stale", async () => {
    replies.push(
      () => problem(403, "CSRF_TOKEN_INVALID"),
      () => {
        document.cookie = "XSRF-TOKEN=new-token; path=/";
        return new Response(null, { status: 204 });
      },
      () => new Response(JSON.stringify({ ok: true }), { status: 200, headers: { "content-type": "application/json" } }),
    );
    const result = await request<{ ok: boolean }>({ method: "POST", path: "/api/v1/x", body: {}, idempotencyKey: "k1" });

    expect(result).toEqual({ ok: true });
    expect(calls.map((c) => `${c.method} ${c.url}`)).toEqual([
      "POST /api/v1/x",
      "GET /api/v1/auth/csrf",
      "POST /api/v1/x",
    ]);
    expect(calls[0]!.headers.get("X-XSRF-TOKEN")).toBe("old-token");
    expect(calls[2]!.headers.get("X-XSRF-TOKEN")).toBe("new-token");
    // The retry is the same request: same idempotency key.
    expect(calls[2]!.headers.get("Idempotency-Key")).toBe("k1");
  });

  it("does not loop when the fresh token is refused too", async () => {
    replies.push(
      () => problem(403, "CSRF_TOKEN_INVALID"),
      () => new Response(null, { status: 204 }),
      () => problem(403, "CSRF_TOKEN_INVALID"),
    );
    await expect(request({ method: "POST", path: "/api/v1/x", body: {} })).rejects.toMatchObject({
      code: "CSRF_TOKEN_INVALID",
    });
    expect(calls).toHaveLength(3);
  });

  it("never sends the CSRF header on reads", async () => {
    replies.push(() => new Response("[]", { status: 200, headers: { "content-type": "application/json" } }));
    await request({ method: "GET", path: "/api/v1/wards" });
    expect(calls[0]!.headers.has("X-XSRF-TOKEN")).toBe(false);
  });

  it("tells the app when the session has ended, except for the calls that check the session itself", async () => {
    const ended = vi.fn();
    const stop = onSessionEnded(ended);
    replies.push(
      () => problem(401, "SESSION_EXPIRED"),
      () => problem(401, "AUTHENTICATION_REQUIRED"),
    );
    await expect(request({ method: "GET", path: "/api/v1/wards" })).rejects.toBeInstanceOf(ApiError);
    await expect(request({ method: "GET", path: "/api/v1/auth/session" })).rejects.toBeInstanceOf(ApiError);
    stop();
    expect(ended).toHaveBeenCalledTimes(1);
    expect(ended).toHaveBeenCalledWith("SESSION_EXPIRED");
  });

  it("separates a sleeping or unreachable server from a refusal", async () => {
    replies.push(
      () => new Response("", { status: 502 }),
      () => problem(409, "BED_OCCUPIED", "Bed M-3 is occupied."),
      () => Promise.reject(new TypeError("Failed to fetch")),
    );
    const asleep = await request({ method: "GET", path: "/api/v1/wards" }).catch((e: ApiError) => e);
    const refused = (await request({ method: "POST", path: "/api/v1/admissions", body: {} }).catch((e: unknown) => e)) as ApiError;
    const offline = await request({ method: "POST", path: "/api/v1/admissions", body: {} }).catch((e: ApiError) => e);

    expect(asleep).toMatchObject({ kind: "unavailable", code: "UPSTREAM_UNAVAILABLE", outcomeUnknown: true });
    expect(refused).toMatchObject({ kind: "problem", code: "BED_OCCUPIED", detail: "Bed M-3 is occupied.", requestId: "req-1" });
    expect(refused.outcomeUnknown).toBe(false);
    // A write that failed in the network may still have been applied: the UI must offer a retry with the same key.
    expect(offline).toMatchObject({ kind: "unavailable", code: "NETWORK_ERROR", outcomeUnknown: true });
  });

  it("gives up after its timeout and says so", async () => {
    replies.push(
      () =>
        new Promise<Response>((_, reject) => {
          setTimeout(() => reject(new DOMException("aborted", "TimeoutError")), 30);
        }),
    );
    const error = await request({ method: "GET", path: "/api/v1/wards" }, { timeoutMs: 10 }).catch((e: ApiError) => e);
    expect(error).toMatchObject({ kind: "timeout", code: "CLIENT_TIMEOUT" });
  });
});
