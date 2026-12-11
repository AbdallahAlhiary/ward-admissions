import { expect, PASSWORD, signIn, sql, test } from "./support";

test.describe("signing in and out", () => {
  test.use({ allowHttp: [401] });

  test("a wrong password is refused without saying which part was wrong", async ({ page }) => {
    await page.goto("/");
    await expect(page).toHaveURL(/\/sign-in/);
    await page.getByLabel("Username").fill("demo.nurse");
    await page.getByLabel("Password").fill("not the password");
    await page.getByRole("button", { name: "Sign in", exact: true }).click();
    await expect(page.getByRole("alert")).toContainText(/username or password/i);
    await expect(page).toHaveURL(/\/sign-in/);
  });

  test("each role lands on its own start page and signing out ends the session on the server", async ({ page }) => {
    await signIn(page, "admin");
    await expect(page.getByRole("heading", { level: 1, name: "Hospital overview" })).toBeVisible();
    await page.getByRole("button", { name: /Account menu/ }).click();
    await page.getByRole("button", { name: "Sign out" }).click();
    await expect(page).toHaveURL(/\/sign-in\?reason=signed-out/);
    await expect(page.getByText("You have been signed out.")).toBeVisible();
    // The pages are closed to this browser now.
    await page.goto("/beds");
    await expect(page).toHaveURL(/\/sign-in\?next=%2Fbeds/);
    const session = await page.evaluate(async () => (await fetch("/api/v1/auth/session")).json());
    expect(session).toEqual({ signedIn: false, user: null });

    await signIn(page, "doctor");
    await expect(page.getByRole("heading", { level: 1, name: /Dr Sana Khatib/ })).toBeVisible();
    await signIn(page, "nurse");
    await expect(page.getByRole("heading", { level: 1, name: "General Medicine" })).toBeVisible();
  });

  test("a link opened before signing in leads back to the same page afterwards", async ({ page }) => {
    await page.goto("/worklist");
    await expect(page).toHaveURL(/\/sign-in\?next=%2Fworklist/);
    await page.getByLabel("Username").fill("demo.nurse");
    await page.getByLabel("Password").fill(PASSWORD);
    await page.getByRole("button", { name: "Sign in", exact: true }).click();
    await expect(page.getByRole("heading", { level: 1, name: "Worklist" })).toBeVisible();
  });
});

test.describe("sessions and CSRF", () => {
  test.use({ allowHttp: [401, 403] });

  test("a session past its maximum lifetime sends the user to sign in, then back to where they were", async ({ page }) => {
    await signIn(page, "nurse");
    await page.goto("/beds");
    await expect(page.getByRole("heading", { level: 1, name: "Bed board" })).toBeVisible();
    // Age the server-side session beyond its 12-hour limit, as if the shift had long ended.
    sql(
      "update spring_session set creation_time = creation_time - 13 * 3600 * 1000 " +
        "where principal_name = (select id::text from staff_member where username = 'demo.nurse')",
    );
    await page.getByRole("button", { name: "Refresh" }).click();
    await expect(page).toHaveURL(/\/sign-in\?reason=expired&next=%2Fbeds/);
    await expect(page.getByText("Your session has ended. Sign in again to continue.")).toBeVisible();
    // Nothing from the previous session is still on screen or in the page's cache.
    await expect(page.getByText("WA-")).toHaveCount(0);
    await page.getByLabel("Username").fill("demo.nurse");
    await page.getByLabel("Password").fill(PASSWORD);
    await page.getByRole("button", { name: "Sign in", exact: true }).click();
    await expect(page.getByRole("heading", { level: 1, name: "Bed board" })).toBeVisible();
  });

  test("a write refused for a stale CSRF token is sent again once with a fresh token", async ({ page }) => {
    await signIn(page, "nurse");
    await page.goto("/beds");
    // The first write carries a token the server never issued, as when the token rotated in another tab.
    const writes: { status: number; token: string }[] = [];
    let tampered = false;
    await page.route("**/api/v1/beds/*/out-of-service", async (route) => {
      const headers = route.request().headers();
      if (!tampered) {
        tampered = true;
        headers["x-xsrf-token"] = "0123456789abcdef0123456789abcdef";
      }
      const response = await route.fetch({ headers });
      writes.push({ status: response.status(), token: headers["x-xsrf-token"]! });
      await route.fulfill({ response });
    });
    // Any free bed will do. The demo data is seeded relative to the time of the reset, so which beds are free
    // depends on the hour the suite runs.
    const take = page.getByRole("button", { name: /^Take bed .+ out of service$/ }).first();
    const label = (await take.getAttribute("aria-label"))!.replace(/^Take bed (.+) out of service$/, "$1");
    const bed = page.getByTestId(`bed-${label}`);
    await bed.getByRole("button", { name: /out of service/i }).click();
    const dialog = page.getByRole("dialog");
    await dialog.getByLabel("Reason").fill("Mattress replacement");
    await dialog.getByRole("button", { name: "Take out of service" }).click();
    await expect(bed).toContainText("Mattress replacement");
    expect(writes.map((w) => w.status)).toEqual([403, 204]);
    expect(writes[1]!.token).not.toBe(writes[0]!.token);

    await page.unrouteAll();
    await bed.getByRole("button", { name: /Return/ }).click();
    await page.getByRole("dialog").getByRole("button", { name: "Return to service" }).click();
    await expect(bed).toContainText("Available");
  });
});

test.describe("what each role can reach", () => {
  test.use({ allowHttp: [403, 404] });

  test("pages of another role say so instead of half-loading", async ({ page }) => {
    await signIn(page, "nurse");
    for (const path of ["/admin/staff", "/admit", "/reports"]) {
      await page.goto(path);
      await expect(page.getByRole("heading", { name: "Not available for your role" })).toBeVisible();
    }
    await expect(page.getByRole("navigation", { name: "Main" }).getByRole("link", { name: "Staff" })).toHaveCount(0);
  });

  test("administrators see capacity but not patients, even by typing a patient's address", async ({ page }) => {
    const patientId = sql("select id from patient order by registered_at limit 1");
    await signIn(page, "admin");
    await page.goto("/beds");
    await expect(page.getByText("Patient details are not shown to administrators.")).toBeVisible();
    await expect(page.getByText(/WA-\d{7}/)).toHaveCount(0);
    await page.goto(`/patients/${patientId}`);
    await expect(page.getByRole("heading", { name: "Not available for your role" })).toBeVisible();
    // The server refuses too: the page guard is not the protection.
    const status = await page.evaluate(async (id) => (await fetch(`/api/v1/patients/${id}`)).status, patientId);
    expect(status).toBe(403);
  });

  test("a nurse cannot open the record of a patient on a ward they are not assigned to", async ({ page }) => {
    const admission = sql(
      "select s.admission_id from bed_stay s join ward w on w.id = s.ward_id " +
        "where w.code = 'SURG' and s.ended_at is null limit 1",
    );
    await signIn(page, "nurse");
    await page.goto(`/admissions/${admission}`);
    await expect(page.getByText("You do not have access to this")).toBeVisible();
    await expect(page.getByText(/WA-\d{7}/)).toHaveCount(0);
  });
});
