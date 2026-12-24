import { execFileSync } from "node:child_process";
import { test as base, expect, type Browser, type Page } from "@playwright/test";

export const PASSWORD = process.env.DEMO_PASSWORD ?? "local e2e only";
export type Role = "admin" | "doctor" | "nurse";

/**
 * Every test fails on a browser console error, an uncaught exception or a request the app did not expect to fail.
 * A test that provokes a failure on purpose lists the statuses it expects with test.use({ allowHttp: [...] }).
 */
export const test = base.extend<{ allowHttp: number[]; guard: void }>({
  allowHttp: [[], { option: true }],
  guard: [
    async ({ page, allowHttp, browserName }, use) => {
      const problems: string[] = [];
      page.on("console", (m) => {
        if (m.type() !== "error") return;
        // The browser logs every failed response as a console error; those are judged below instead.
        if (/Failed to load resource|status of \d{3}/.test(m.text())) return;
        problems.push(`console: ${m.text()}`);
      });
      page.on("pageerror", (e) => {
        // WebKit reports a same-origin fetch cut off by leaving the page as "Fetch API cannot load <url> due to
        // access control checks", and Playwright passes it on as a page error. The app's own API cannot fail an
        // access control check (it is the same origin), so this only means a test navigated mid-request.
        if (browserName === "webkit" && /\/api\/v1\/\S* due to access control checks\.$/.test(e.message)) return;
        problems.push(`page error: ${e.message}`);
      });
      page.on("response", (r) => {
        if (r.status() >= 400 && !allowHttp.includes(r.status())) {
          problems.push(`HTTP ${r.status()} ${r.request().method()} ${r.url()}`);
        }
      });
      await use();
      expect(problems, "console errors and unexpected failed requests").toEqual([]);
    },
    { auto: true },
  ],
});
export { expect };

export async function signIn(page: Page, role: Role) {
  await page.context().clearCookies(); // whoever was signed in before
  await page.goto("/sign-in");
  await page.getByLabel("Username").fill(`demo.${role}`);
  await page.getByLabel("Password").fill(PASSWORD);
  await page.getByRole("button", { name: "Sign in", exact: true }).click();
  await expect(page).not.toHaveURL(/sign-in/);
}

/** A second, independent browser session (another person at another computer). */
export async function otherUser(browser: Browser, role: Role) {
  const context = await browser.newContext({ timezoneId: "Asia/Amman", locale: "en-GB" });
  const page = await context.newPage();
  await signIn(page, role);
  return { page, close: () => context.close() };
}

/** Runs SQL in the e2e database container, for the few things a browser cannot do (such as ageing a session). */
export function sql(statement: string): string {
  const container = process.env.E2E_DB_CONTAINER ?? "ward-web-e2e-db";
  return execFileSync("docker", ["exec", container, "psql", "-U", "ward", "-d", "ward_admissions", "-Atc", statement], {
    encoding: "utf8",
  }).trim();
}

/** Puts the demo hospital back to its starting state, for tests that need free beds. Everybody is signed out. */
export async function resetDemo(page: Page) {
  await signIn(page, "admin");
  await page.waitForLoadState("networkidle"); // a reset waits for no one: it is refused while records are being read
  const token = (await page.context().cookies()).find((c) => c.name === "XSRF-TOKEN")!.value;
  const answer = await page.request.post("/api/v1/demo/reset", { headers: { "X-XSRF-TOKEN": decodeURIComponent(token) } });
  expect(answer.ok(), await answer.text()).toBe(true);
}

/** A fictional name no other test uses. */
export function uniqueName(prefix: string) {
  const letters = "abcdefghijklmnopqrstuvwxyz";
  let tail = "";
  for (let i = 0; i < 6; i++) tail += letters[Math.floor(Math.random() * letters.length)];
  return `${prefix}${tail}`;
}

export async function registerPatient(page: Page, opts: { given: string; family: string; dob?: string; sex?: string }) {
  await page.goto("/patients/new");
  await page.getByLabel("Given name").fill(opts.given);
  await page.getByLabel("Family name").fill(opts.family);
  await page.getByLabel("Date of birth").fill(opts.dob ?? "1988-05-14");
  await page.getByLabel("Sex").selectOption(opts.sex ?? "FEMALE");
  await page.getByRole("button", { name: "Register patient" }).click();
  await expect(page.getByRole("heading", { level: 1, name: `${opts.given} ${opts.family}` })).toBeVisible();
  return new URL(page.url()).pathname.split("/patients/")[1]!;
}

/** Admits a registered patient through the four-step flow and returns the admission page's id. */
export async function admit(page: Page, patient: { id: string }, opts: { bed?: string; ward?: string; reason?: string } = {}) {
  await page.goto(`/admit?patient=${patient.id}`);
  await expect(page.getByRole("heading", { name: "Where to?" })).toBeVisible();
  if (opts.ward) {
    const ward = page.getByLabel("Ward");
    await ward.selectOption((await ward.locator("option", { hasText: opts.ward }).getAttribute("value"))!);
  }
  if (opts.bed) await pickBed(page, opts.bed);
  await page.getByRole("button", { name: "Continue" }).click();
  await page.getByLabel("Reason for admission").fill(opts.reason ?? "Community-acquired pneumonia");
  await page.getByRole("button", { name: "Review" }).click();
  await page.getByRole("button", { name: "Confirm admission" }).click();
  await expect(page).toHaveURL(/\/admissions\//);
  return new URL(page.url()).pathname.split("/admissions/")[1]!;
}

/** Bed choices are cards whose radio button is drawn by the label: pick one the way a user does, by its card. */
export async function pickBed(page: Page, label: string) {
  await page.locator("label.bed-option").filter({ has: page.getByText(label, { exact: true }) }).click();
  await expect(page.getByRole("radio", { name: new RegExp(`^${label}\\b`) })).toBeChecked();
}

/** The ward with the most free beds right now, so a test does not depend on what earlier tests admitted. */
export function roomiestWard(): string {
  return sql(
    "select w.name from ward w join bed b on b.ward_id = w.id where b.status = 'IN_SERVICE' " +
      "and not exists (select 1 from bed_stay s where s.bed_id = b.id and s.ended_at is null) " +
      "group by w.name order by count(*) desc, w.name limit 1",
  );
}
