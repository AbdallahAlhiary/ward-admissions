import { admit, expect, registerPatient, roomiestWard, signIn, sql, test, uniqueName } from "./support";

test.describe("a sleeping or failing server", () => {
  test.use({ allowHttp: [502, 503] });

  test("while the server starts, the app says so with the real waiting time, then continues by itself", async ({ page }) => {
    let healthCalls = 0;
    // The hosting proxy answers 502 while the free-tier server is starting.
    await page.route("**/api/v1/health", async (route) => {
      healthCalls++;
      if (healthCalls <= 2) await route.fulfill({ status: 502, body: "" });
      else await route.continue();
    });
    await page.goto("/sign-in");
    await expect(page.getByRole("heading", { name: "Starting the server" })).toBeVisible();
    await expect(page.getByText(/Waiting for \d+ s/)).toBeVisible();
    await expect(page.getByText(/%/)).toHaveCount(0); // no invented progress
    await expect(page.getByLabel("Username")).toBeVisible({ timeout: 30_000 });
    expect(healthCalls).toBeGreaterThanOrEqual(3);
  });

  test("a write whose answer was lost is retried with the same key and applied once", async ({ page }) => {
    await signIn(page, "doctor");
    const patient = await registerPatient(page, { given: uniqueName("Nour"), family: "Jaber" });
    const admission = await admit(page, { id: patient }, { ward: roomiestWard() });

    // The first attempt reaches the server, but the browser only sees a proxy failure.
    const keys: string[] = [];
    let first = true;
    await page.route("**/api/v1/admissions/*/procedure-orders", async (route) => {
      keys.push(route.request().headers()["idempotency-key"] ?? "");
      if (first) {
        first = false;
        await route.fetch(); // the order is saved...
        await route.fulfill({ status: 502, body: "" }); // ...but the answer is lost
      } else {
        await route.continue();
      }
    });
    await page.getByRole("button", { name: "Order procedure" }).click();
    const dialog = page.getByRole("dialog", { name: "Order a procedure" });
    await dialog.getByLabel("Procedure").selectOption({ label: "Full blood count (BLOOD-CBC)" });
    await dialog.getByRole("button", { name: "Place order" }).click();
    await expect(dialog.getByRole("alert")).toContainText("Not confirmed");
    await dialog.getByRole("button", { name: "Retry safely" }).click();
    await expect(dialog).toBeHidden();

    expect(keys).toHaveLength(2);
    expect(keys[0]).toBe(keys[1]);
    expect(sql(`select count(*) from procedure_order where admission_id = '${admission}' and code = 'BLOOD-CBC'`)).toBe("1");
  });

  test("a page whose data cannot be loaded says what happened and recovers on retry", async ({ page }) => {
    await signIn(page, "nurse");
    let fail = true;
    await page.route("**/api/v1/worklist", (route) =>
      fail ? route.fulfill({ status: 503, contentType: "application/problem+json", body: JSON.stringify({ status: 503, code: "STORAGE_UNAVAILABLE", detail: "The database is not available." }) }) : route.continue(),
    );
    await page.goto("/worklist");
    // Reads are retried three times with backoff (about 14 s) before the error is shown.
    await expect(page.getByRole("alert")).toBeVisible({ timeout: 30_000 });
    await expect(page.getByRole("alert")).not.toContainText(/stack|exception|sql/i);
    fail = false;
    await page.getByRole("button", { name: "Try again" }).click();
    await expect(page.getByRole("heading", { name: "Due procedures" })).toBeVisible();
  });
});
