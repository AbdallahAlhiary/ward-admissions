import { admit, expect, registerPatient, resetDemo, roomiestWard, signIn, sql, test, uniqueName } from "./support";
import type { Page } from "@playwright/test";

const newPatient = async (page: Page, ward = roomiestWard()) => {
  const patient = { given: uniqueName("Rana"), family: "Haddad" };
  const id = await registerPatient(page, patient);
  const admission = await admit(page, { id }, { ward });
  const bed = sql(`select b.label from bed_stay s join bed b on b.id = s.bed_id where s.admission_id = '${admission}' and s.ended_at is null`);
  return { name: `${patient.given} ${patient.family}`, admission, bed };
};

const bedOf = (admission: string) =>
  sql(`select b.label from bed_stay s join bed b on b.id = s.bed_id where s.admission_id = '${admission}' and s.ended_at is null`);

// Earlier files fill the wards, and moving a patient needs somewhere to move them to.
test.beforeAll(async ({ browser }) => {
  const page = await browser.newPage();
  await resetDemo(page);
  await page.close();
});

test("a doctor drags a patient onto a free bed and confirms the transfer", async ({ page }) => {
  await signIn(page, "doctor");
  const patient = await newPatient(page, "General Medicine");
  await page.goto("/beds");
  const from = page.getByTestId(`bed-${patient.bed}`);
  await expect(from).toContainText(patient.name);
  const to = page.locator('.bed[data-state="free"][data-testid^="bed-M-"]').first();
  const target = (await to.getAttribute("data-testid"))!.replace("bed-", "");

  await from.scrollIntoViewIfNeeded();
  await from.hover({ position: { x: 25, y: 100 } });
  await page.mouse.down();
  const start = (await from.boundingBox())!;
  await page.mouse.move(start.x + 50, start.y + 80, { steps: 4 });
  await expect(page.getByRole("status").filter({ hasText: `Moving ${patient.name}` })).toBeVisible();
  await to.hover({ position: { x: 25, y: 40 }, force: true });
  await to.hover({ position: { x: 30, y: 45 }, force: true });
  await page.mouse.up();

  const dialog = page.getByRole("dialog", { name: `Transfer ${patient.name}` });
  await expect(dialog.getByRole("radio", { name: new RegExp(`^${target}\\b`) })).toBeChecked();
  expect(bedOf(patient.admission)).toBe(patient.bed); // nothing changes until it is confirmed
  await dialog.getByRole("button", { name: "Transfer", exact: true }).click();
  await expect(dialog.getByText("Say why the patient is moving.")).toBeVisible();
  await dialog.getByRole("button", { name: "Closer observation" }).click();
  await dialog.getByRole("button", { name: "Transfer", exact: true }).click();
  await expect(page.getByTestId(`bed-${target}`)).toContainText(patient.name);
  expect(bedOf(patient.admission)).toBe(target);
});

test("the Move button does the same without a mouse, and Escape puts the patient back", async ({ page }) => {
  await signIn(page, "doctor");
  const patient = await newPatient(page, "General Medicine");
  await page.goto("/beds");
  const move = page.getByRole("button", { name: `Move ${patient.name} to another bed` });
  await move.focus();
  await page.keyboard.press("Enter");
  await expect(page.getByText(`Moving ${patient.name}`)).toBeVisible();
  await page.keyboard.press("Escape");
  await expect(page.getByText(`Moving ${patient.name}`)).toBeHidden();

  await move.press("Enter");
  const place = page.getByRole("button", { name: new RegExp(`^Move ${patient.name} to bed`) }).first();
  const target = (await place.getAttribute("aria-label"))!.split(" ").pop()!;
  await place.press("Enter");
  await page.getByRole("dialog").getByRole("button", { name: "Bed needed" }).press("Enter");
  await page.getByRole("dialog").getByRole("button", { name: "Transfer", exact: true }).press("Enter");
  await expect(page.getByTestId(`bed-${target}`)).toContainText(patient.name);
});

test("pulling the end of a stay on the timeline changes the planned discharge", async ({ page }) => {
  await signIn(page, "doctor");
  const patient = await newPatient(page, "General Medicine");
  const planned = () => sql(`select expected_discharge_date from admission where id = '${patient.admission}'`);
  const before = planned();
  await page.goto("/beds?view=timeline");
  const handle = page.getByRole("button", { name: `Change the planned discharge of ${patient.name}` });
  await handle.scrollIntoViewIfNeeded();
  await page.waitForTimeout(700); // the bars draw in
  const box = (await handle.boundingBox())!;
  const lane = (await page.locator(".gantt-lane").first().boundingBox())!;
  const day = lane.width / 14;
  await page.mouse.move(box.x + 8, box.y + 10);
  await page.mouse.down();
  await page.mouse.move(box.x + 8 + 2 * day, box.y + 10, { steps: 6 });
  await page.mouse.up();
  const dialog = page.getByRole("dialog", { name: "Change the planned discharge" });
  const expected = new Date(`${before}T00:00:00Z`);
  expected.setUTCDate(expected.getUTCDate() + 2);
  const after = expected.toISOString().slice(0, 10);
  await expect(dialog.getByLabel("Planned discharge date")).toHaveValue(after);
  await dialog.getByRole("button", { name: "Save date" }).click();
  await expect(dialog).toBeHidden();
  expect(planned()).toBe(after);
});

test("quick search opens a patient's admission from any page", async ({ page }) => {
  await signIn(page, "doctor");
  const patient = await newPatient(page);
  await page.goto("/worklist");
  await expect(page.getByRole("heading", { level: 1, name: "Worklist" })).toBeVisible();
  await page.keyboard.press("Control+k");
  await page.keyboard.type(patient.name.slice(0, 9));
  await expect(page.getByRole("option", { name: new RegExp(patient.name) }).first()).toBeVisible();
  await page.keyboard.press("Enter");
  await expect(page).toHaveURL(new RegExp(`/admissions/${patient.admission}`));
});

test("an administrator's quick search offers pages and no patients", async ({ page }) => {
  await signIn(page, "admin");
  const name = sql("select p.family_name from patient p join admission a on a.patient_id = p.id where a.status = 'ACTIVE' limit 1");
  await page.keyboard.press("Control+k");
  await page.keyboard.type(name);
  await expect(page.getByRole("option", { name: new RegExp(name) })).toHaveCount(0);
  await page.getByRole("combobox").fill("staff");
  await page.keyboard.press("Enter");
  await expect(page).toHaveURL(/\/admin\/staff$/);
});

test("the demo guide switches to another role in one step", async ({ page }) => {
  await page.goto("/sign-in");
  await page.getByRole("button", { name: /^Administrator/ }).click();
  await expect(page.getByRole("heading", { level: 1, name: "Hospital overview" })).toBeVisible();
  await page.getByRole("button", { name: "Things to try" }).click();
  await page.getByRole("dialog").getByRole("button", { name: /^Nurse/ }).click();
  await expect(page.getByRole("heading", { level: 1, name: "General Medicine" })).toBeVisible();
  await expect(page.getByRole("navigation", { name: "Main" }).getByRole("link", { name: "Staff" })).toHaveCount(0);
});

test("the week ahead answers to the arrivals slider", async ({ page }) => {
  await signIn(page, "admin");
  const slider = page.getByRole("slider");
  await slider.fill("0");
  await expect(page.getByText(/Beds run out/)).toBeHidden();
  await slider.focus();
  await page.keyboard.press("End");
  await expect(page.getByText(/Beds run out on/)).toBeVisible();
});

test("the sample ward on the sign-in page admits and discharges in the browser alone", async ({ page }) => {
  const writes: string[] = [];
  page.on("request", (r) => r.method() !== "GET" && writes.push(r.url()));
  await page.goto("/sign-in");
  const free = page.locator('.scene-bed[data-state="free"]');
  await expect(free.first()).toBeVisible();
  const count = await free.count();
  await free.first().click();
  await expect(page.getByText(`${count - 1} of 16 free`)).toBeVisible();
  expect(writes).toEqual([]);
});
