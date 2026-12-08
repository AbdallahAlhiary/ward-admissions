import { readFileSync } from "node:fs";
import { expect, signIn, sql, test, uniqueName } from "./support";

test("an administrator builds a new ward, staffs it, and the new nurse can sign in and see it", async ({ page, browser }) => {
  await signIn(page, "admin");
  const code = ("C" + uniqueName("").toUpperCase()).slice(0, 5);

  await page.goto("/admin/wards");
  await page.getByRole("button", { name: "New ward" }).click();
  let dialog = page.getByRole("dialog", { name: "New ward" });
  await dialog.getByLabel("Code").fill(code);
  await dialog.getByLabel("Name").fill(`Cardiology ${code}`);
  await dialog.getByRole("button", { name: "Create ward" }).click();
  await expect(dialog).toBeHidden();

  const panel = page.locator(".panel").filter({ hasText: `Cardiology ${code}` });
  await panel.getByRole("button", { name: "Add room" }).click();
  dialog = page.getByRole("dialog");
  await dialog.getByLabel("Room name").fill("Room 9");
  await dialog.getByRole("button", { name: "Add room" }).click();
  await expect(dialog).toBeHidden();
  await panel.getByRole("button", { name: "Add a bed to Room 9" }).click();
  dialog = page.getByRole("dialog");
  await dialog.getByLabel("Bed label").fill("C-1");
  await dialog.getByRole("button", { name: "Add bed" }).click();
  await expect(dialog).toBeHidden();
  await expect(panel.locator(".bed")).toHaveCount(1);
  await expect(panel).toContainText("1 available");

  // A new nurse account, assigned to the new ward, with a temporary password.
  const username = uniqueName("n.");
  const temporary = "Temporary-pass-2026";
  await page.goto("/admin/staff");
  await page.getByRole("button", { name: "New account" }).click();
  dialog = page.getByRole("dialog", { name: "New staff account" });
  await dialog.getByLabel("Display name").fill(`Nurse ${username}`);
  await dialog.getByLabel("Username").fill(username);
  await dialog.getByLabel("Role").selectOption("NURSE");
  await dialog.getByLabel("Temporary password").fill(temporary);
  await dialog.getByRole("button", { name: "Create account" }).click();
  await expect(dialog).toBeHidden();
  const row = page.getByRole("row").filter({ hasText: username });
  await row.getByRole("button", { name: /^Assign .* to a ward$/ }).click();
  dialog = page.getByRole("dialog");
  const ward = dialog.getByLabel("Ward");
  await ward.selectOption((await ward.locator("option", { hasText: code }).getAttribute("value"))!);
  await dialog.getByRole("button", { name: "Assign" }).click();
  await expect(row).toContainText(code);

  // The nurse must replace the temporary password before anything else.
  const context = await browser.newContext({ timezoneId: "Asia/Amman", locale: "en-GB" });
  const nurse = await context.newPage();
  await nurse.goto("/sign-in");
  await nurse.getByLabel("Username").fill(username);
  await nurse.getByLabel("Password").fill(temporary);
  await nurse.getByRole("button", { name: "Sign in", exact: true }).click();
  await expect(nurse).toHaveURL(/\/account\?required=1/);
  await nurse.getByLabel("Current password").fill(temporary);
  await nurse.getByLabel("New password", { exact: true }).fill("a long new password for the ward");
  await nurse.getByLabel("Repeat the new password").fill("a long new password for the ward");
  await nurse.getByRole("button", { name: /Change password/ }).click();
  await expect(nurse.getByRole("heading", { level: 1, name: `Cardiology ${code}` })).toBeVisible(); // their ward's overview
  await nurse.goto("/beds");
  await expect(nurse.getByRole("heading", { name: new RegExp(`Cardiology ${code}`) })).toBeVisible();
  await context.close();
});

test("retiring a procedure keeps its history but removes it from the order form", async ({ page }) => {
  await signIn(page, "admin");
  const code = ("T-" + uniqueName("").toUpperCase()).slice(0, 8);
  await page.goto("/admin/procedures");
  await page.getByRole("button", { name: "New procedure" }).click();
  const dialog = page.getByRole("dialog", { name: "New procedure" });
  await dialog.getByLabel("Code").fill(code);
  await dialog.getByLabel("Name").fill(`Blood glucose ${code}`);
  await dialog.getByRole("button", { name: "Add to catalogue" }).click();
  await expect(dialog).toBeHidden();
  const row = page.getByRole("row").filter({ hasText: code });
  await expect(row).toContainText("Orderable");
  await row.getByRole("button", { name: `Retire Blood glucose ${code}` }).click();
  await page.getByRole("dialog", { name: `Retire Blood glucose ${code}?` }).getByRole("button", { name: "Retire", exact: true }).click();
  await expect(row).toContainText("Retired");
  expect(sql(`select active from procedure_type where code = '${code}'`)).toBe("f");
});

test("reports come from the stored records and download in each format", async ({ page }) => {
  await signIn(page, "admin");
  await page.goto("/reports");
  const occupied = sql(
    "select count(*) from bed_stay s join ward w on w.id = s.ward_id where w.code = 'MED' and s.ended_at is null",
  );
  const medRow = page.getByRole("row").filter({ hasText: "General Medicine" });
  await expect(medRow.getByRole("cell").nth(3)).toHaveText(occupied);

  for (const [format, check] of [
    ["CSV", (t: string) => t.startsWith("ward") || t.includes("General Medicine")],
    ["TEXT", (t: string) => t.includes("General Medicine")],
    ["XML", (t: string) => t.startsWith("<?xml")],
  ] as const) {
    const download = page.waitForEvent("download");
    await page.getByRole("group", { name: "Download" }).getByRole("button", { name: format }).click();
    const file = await download;
    expect(file.suggestedFilename()).toMatch(/occupancy/);
    expect(check(readFileSync((await file.path())!, "utf8"))).toBe(true);
  }

  await page.getByRole("button", { name: "Admissions and discharges" }).click();
  await expect(page.getByRole("img", { name: /admissions and discharges/i })).toBeVisible();
});

test("the audit trail shows administrative events in full and clinical ones without details", async ({ page }) => {
  await signIn(page, "admin");
  await page.goto("/admin/audit");
  await expect(page.getByRole("row").filter({ hasText: "Login succeeded" }).first()).toContainText("demo.admin");
  await page.getByLabel("Action").selectOption("PATIENT_ADMITTED");
  const rows = page.getByRole("row").filter({ hasText: "Patient admitted" });
  await expect(rows.first()).toContainText("Clinical details hidden");
  await expect(page.getByText(/WA-\d{7}/)).toHaveCount(0);
});

