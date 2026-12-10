import { expect, test } from "@playwright/test";

// Run by scripts/proxy-e2e.sh: the real API (demo profile, proxy secret required, Secure cookies) behind the Pages
// Function served by `wrangler pages dev`, which is the same runtime (workerd) Cloudflare uses.
const API_DIRECT = process.env.API_DIRECT ?? "http://127.0.0.1:8081";
const PASSWORD = process.env.DEMO_PASSWORD ?? "";

async function signIn(page: import("@playwright/test").Page, username: string) {
  return page.evaluate(
    async ({ username, password }) => {
      await fetch("/api/v1/auth/csrf");
      const token = document.cookie
        .split("; ")
        .find((c) => c.startsWith("__Host-XSRF-TOKEN="))
        ?.split("=")[1];
      const response = await fetch("/api/v1/auth/login", {
        method: "POST",
        headers: { "content-type": "application/json", "x-xsrf-token": token ?? "" },
        body: JSON.stringify({ username, password }),
      });
      return { status: response.status, body: await response.json() };
    },
    { username, password: PASSWORD },
  );
}

test("the site and its API share one origin, and the session cookie is host-only and HttpOnly", async ({ page, context }) => {
  await page.goto("/");
  const signedIn = await signIn(page, "demo.nurse");
  expect(signedIn.status).toBe(200);
  expect(signedIn.body.role).toBe("NURSE");

  const session = (await context.cookies()).find((c) => c.name === "__Host-WARDSESSION");
  expect(session).toMatchObject({ httpOnly: true, secure: true, sameSite: "Lax", path: "/" });
  expect(session?.domain).toBe(new URL(process.env.PAGES_URL ?? "https://ward-admissions.test:8788").hostname); // host-only

  const me = await page.evaluate(async () => (await fetch("/api/v1/auth/me")).status);
  expect(me).toBe(200);
});

test("signing out through the proxy ends the session on the server", async ({ page }) => {
  await page.goto("/");
  await signIn(page, "demo.doctor");
  const after = await page.evaluate(async () => {
    const token = document.cookie
      .split("; ")
      .find((c) => c.startsWith("__Host-XSRF-TOKEN="))
      ?.split("=")[1];
    await fetch("/api/v1/auth/logout", { method: "POST", headers: { "x-xsrf-token": token ?? "" } });
    return (await fetch("/api/v1/auth/me")).status;
  });
  expect(after).toBe(401);
});

test("API responses through the proxy are never cached and carry no CORS headers", async ({ request }) => {
  const response = await request.get("/api/v1/demo");
  expect(response.status()).toBe(200);
  expect(response.headers()["cache-control"]).toBe("no-store");
  expect(response.headers()["access-control-allow-origin"]).toBeUndefined();
});

test("going around the proxy to the API gets nothing, even with a stolen session cookie", async ({ page, context, playwright }) => {
  await page.goto("/");
  await signIn(page, "demo.admin");
  const cookie = (await context.cookies()).find((c) => c.name === "__Host-WARDSESSION")!;
  const direct = await playwright.request.newContext({ baseURL: API_DIRECT });
  for (const path of ["/api/v1/auth/me", "/api/v1/demo", "/api/v1/audit"]) {
    const response = await direct.get(path, {
      headers: {
        cookie: `__Host-WARDSESSION=${cookie.value}`,
        "x-ward-proxy-auth": "guessed-secret-guessed-secret-guessed",
        "x-forwarded-for": "127.0.0.1",
      },
    });
    expect(response.status()).toBe(404);
  }
  await direct.dispose();
});

test("paths outside the API are not proxied", async ({ request }) => {
  for (const path of ["/api/actuator/env", "/api/v2/x", "/api/v1/%2e%2e/actuator/health"]) {
    expect((await request.get(path)).status()).toBe(404);
  }
  // Clients resolve dot segments before sending, so this arrives as /actuator/health: a static path, never the API's.
  const health = await request.get("/api/v1/../../actuator/health");
  expect(await health.text()).not.toContain('"status"');
});

test("the site's pages carry a content security policy, cannot be framed, and hashed assets are cached", async ({ request }) => {
  for (const path of ["/", "/beds"]) {
    const page = await request.get(path);
    expect(page.status()).toBe(200);
    const csp = page.headers()["content-security-policy"] ?? "";
    expect(csp).toContain("script-src 'self'");
    expect(csp).toContain("frame-ancestors 'none'");
    expect(page.headers()["x-content-type-options"]).toBe("nosniff");
    expect(page.headers()["cache-control"] ?? "").not.toContain("immutable");
  }
  const html = await (await request.get("/")).text();
  const script = html.match(/src="(\/assets\/[^"]+\.js)"/)![1]!;
  expect((await request.get(script)).headers()["cache-control"]).toContain("immutable");
});
