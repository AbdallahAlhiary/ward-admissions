import { expect, PASSWORD, signIn, sql, test } from "../e2e/support";

// The app itself through the Pages Function, over HTTPS on a hostname that is not localhost: the same cookies,
// Origin checks and static routing a deployed site has.

test("signing in through the proxy sets secure host-only cookies and the app works on deep links", async ({ page, context }) => {
  await signIn(page, "nurse");
  await expect(page.getByRole("heading", { level: 1, name: "General Medicine" })).toBeVisible();
  const cookies = await context.cookies();
  for (const name of ["__Host-WARDSESSION", "__Host-XSRF-TOKEN"]) {
    const cookie = cookies.find((c) => c.name === name);
    expect(cookie, name).toMatchObject({ secure: true, path: "/" });
    expect(cookie!.domain, name).toBe(new URL(page.url()).hostname);
  }
  expect(cookies.find((c) => c.name === "__Host-WARDSESSION")!.httpOnly).toBe(true);
  // No session material where scripts can read it.
  const stored = await page.evaluate(() => JSON.stringify({ ...localStorage }) + JSON.stringify({ ...sessionStorage }));
  expect(stored).not.toMatch(/WARDSESSION|XSRF/);

  // A reload of an app route is served the app, not a 404, and the session carries over.
  await page.goto("/worklist");
  await expect(page.getByRole("heading", { level: 1, name: "Worklist" })).toBeVisible();
  await page.reload();
  await expect(page.getByRole("heading", { level: 1, name: "Worklist" })).toBeVisible();
});

test.describe("writes", () => {
  test.use({ allowHttp: [403] }); // the forged token's refusal, on purpose

test("a change goes through the proxy, and a forged token is refused then recovered from", async ({ page }) => {
  await signIn(page, "nurse");
  await page.goto("/beds");
  const statuses: number[] = [];
  let tampered = false;
  await page.route("**/api/v1/beds/*/out-of-service", async (route) => {
    const headers = route.request().headers();
    if (!tampered) {
      tampered = true;
      headers["x-xsrf-token"] = "forged-token-forged-token-forged-token";
    }
    const response = await route.fetch({ headers });
    statuses.push(response.status());
    await route.fulfill({ response });
  });
  const bed = page.getByTestId("bed-M-10");
  await bed.getByRole("button", { name: /out of service/i }).click();
  await page.getByRole("dialog").getByLabel("Reason").fill("Proxy test");
  await page.getByRole("dialog").getByRole("button", { name: "Take out of service" }).click();
  await expect(bed).toContainText("Proxy test");
  expect(statuses).toEqual([403, 204]);
  await page.unrouteAll();
  await bed.getByRole("button", { name: /Return/ }).click();
  await page.getByRole("dialog").getByRole("button", { name: "Return to service" }).click();
  await expect(bed).toContainText("Available");
});
});

test.describe("refusals through the proxy", () => {
  test.use({ allowHttp: [401, 403] });

  test("the server's role checks reach the browser unchanged", async ({ page }) => {
    await signIn(page, "nurse");
    const status = await page.evaluate(async () => (await fetch("/api/v1/audit")).status);
    expect(status).toBe(403);
    await page.goto("/admin/audit");
    await expect(page.getByRole("heading", { name: "Not available for your role" })).toBeVisible();
  });

  test("a write from another site is refused by the proxy before it reaches the API", async ({ page, playwright }) => {
    await signIn(page, "nurse");
    const base = new URL(page.url()).origin;
    const api = await playwright.request.newContext({ baseURL: base, ignoreHTTPSErrors: true });
    const response = await api.post("/api/v1/auth/logout", {
      headers: { origin: "https://evil.example", "sec-fetch-site": "cross-site" },
    });
    expect(response.status()).toBe(403);
    expect((await response.json()).code).toBe("CROSS_SITE_REQUEST");
    await api.dispose();
  });

  test("sign-out and an expired session both end in the sign-in page", async ({ page }) => {
    await signIn(page, "doctor");
    await page.getByRole("button", { name: /Account menu/ }).click();
    await page.getByRole("button", { name: "Sign out" }).click();
    await expect(page.getByText("You have been signed out.")).toBeVisible();
    expect(await page.evaluate(async () => (await (await fetch("/api/v1/auth/session")).json()).signedIn)).toBe(false);

    await page.getByLabel("Username").fill("demo.doctor");
    await page.getByLabel("Password").fill(PASSWORD);
    await page.getByRole("button", { name: "Sign in", exact: true }).click();
    await expect(page).not.toHaveURL(/sign-in/);
    await page.goto("/beds");
    // Let the board finish loading first, so the expiry is found by the click below
    // and not by a request that was already on its way.
    const refresh = page.getByRole("button", { name: "Refresh" });
    await expect(refresh).toBeEnabled();
    await expect(page.locator("[aria-busy=true]")).toHaveCount(0);
    sql(
      "update spring_session set creation_time = creation_time - 13 * 3600 * 1000 " +
        "where principal_name = (select id::text from staff_member where username = 'demo.doctor')",
    );
    await refresh.click();
    await expect(page).toHaveURL(/\/sign-in\?reason=expired/);
  });
});
