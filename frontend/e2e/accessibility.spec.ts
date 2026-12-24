import AxeBuilder from "@axe-core/playwright";
import { expect, signIn, sql, test, type Role } from "./support";

// Playwright's trace recorder and axe together crash Firefox's content process now and then ("Page crashed" inside
// axe, never with tracing off; reproduced outside the test runner). A failed check here lists the violations, so
// the trace is not needed.
test.use({ trace: "off" });

const PAGES: Record<Role, string[]> = {
  admin: ["/", "/beds", "/reports", "/admin/wards", "/admin/staff", "/admin/procedures", "/admin/audit", "/account"],
  doctor: ["/", "/beds", "/beds?view=timeline", "/worklist", "/patients", "/patients/new", "/admit", "/reports"],
  nurse: ["/", "/beds", "/worklist", "/patients"],
};

async function axe(page: import("@playwright/test").Page) {
  const result = await new AxeBuilder({ page }).withTags(["wcag2a", "wcag2aa", "wcag21aa", "wcag22aa"]).analyze();
  return result.violations.map((v) => `${v.id}: ${v.nodes.map((n) => n.target.join(" ")).join(", ")}`);
}

test("the sign-in page passes an automated WCAG check in light and dark", async ({ page }) => {
  for (const scheme of ["light", "dark"] as const) {
    // The sample ward holds still, for the same reason as below.
    await page.emulateMedia({ colorScheme: scheme, reducedMotion: "reduce" });
    await page.goto("/sign-in");
    await expect(page.getByLabel("Username")).toBeVisible();
    // Scan the page once the demo accounts and fonts have arrived: axe running while they land crashed Firefox
    // about one run in ten.
    await page.waitForLoadState("networkidle");
    await page.evaluate(() => document.fonts.ready.then(() => undefined));
    expect(await axe(page), scheme).toEqual([]);
  }
});

for (const role of ["admin", "doctor", "nurse"] as const) {
  test(`every ${role} page passes an automated WCAG check in light and dark`, async ({ page }) => {
    test.slow(); // up to nine pages, twice
    await signIn(page, role);
    const admission =
      role === "admin" ? null : sql("select admission_id from bed_stay s join ward w on w.id = s.ward_id where w.code = 'MED' and s.ended_at is null limit 1");
    const paths = admission ? [...PAGES[role], `/admissions/${admission}`] : PAGES[role];
    for (const scheme of ["light", "dark"] as const) {
      await page.emulateMedia({ colorScheme: scheme });
      for (const path of paths) {
        await page.goto(path);
        await page.waitForLoadState("networkidle");
        await expect(page.locator(".skeleton, .spinner")).toHaveCount(0);
        expect(await axe(page), `${scheme} ${path}`).toEqual([]);
      }
    }
  });
}

test("a nurse can complete a worklist item with the keyboard alone", async ({ page }) => {
  await page.goto("/sign-in");
  await page.getByLabel("Username").focus();
  await page.keyboard.type("demo.nurse");
  await page.keyboard.press("Tab");
  await page.keyboard.type(process.env.DEMO_PASSWORD ?? "local e2e only");
  await page.keyboard.press("Enter");
  await expect(page.getByRole("heading", { level: 1, name: "General Medicine" })).toBeVisible();

  // The skip link is the first stop and moves focus to the main content.
  await page.keyboard.press("Tab");
  await expect(page.getByRole("link", { name: "Skip to content" })).toBeFocused();
  await page.keyboard.press("Enter");
  await expect(page.locator("#main")).toBeFocused();

  await page.goto("/worklist");
  const done = page.getByRole("button", { name: /^Record .* as done$/ }).first();
  await done.focus();
  await page.keyboard.press("Enter");
  const dialog = page.getByRole("dialog");
  await expect(dialog).toBeVisible();
  // Escape closes the dialog and focus returns to the button that opened it.
  await page.keyboard.press("Escape");
  await expect(dialog).toBeHidden();
  await expect(done).toBeFocused();

  await page.keyboard.press("Enter");
  await expect(dialog.getByLabel("Outcome note")).toBeVisible();
  await dialog.getByLabel("Outcome note").focus();
  await page.keyboard.type("Done at the bedside");
  await page.keyboard.press("Tab");
  await page.keyboard.press("Tab");
  await expect(dialog.getByRole("button", { name: "Record as done" })).toBeFocused();
  await page.keyboard.press("Enter");
  await expect(dialog).toBeHidden();
  await expect(page.getByRole("status")).toContainText("recorded as done");
});

for (const [device, viewport] of [
  ["phone", { width: 390, height: 844 }],
  ["tablet", { width: 820, height: 1180 }],
] as const) {
  test(`${device}: no page scrolls sideways and the menu works`, async ({ page }) => {
    await page.setViewportSize(viewport);
    for (const role of ["admin", "doctor", "nurse"] as const) {
      await signIn(page, role);
      for (const path of PAGES[role]) {
        await page.goto(path);
        await page.waitForLoadState("networkidle");
        const overflow = await page.evaluate(() => document.documentElement.scrollWidth - window.innerWidth);
        expect(overflow, `${role} ${path}`).toBeLessThanOrEqual(0);
      }
      await page.goto("/");
      await page.getByRole("button", { name: "Open menu" }).click();
      const nav = page.getByRole("navigation", { name: "Main" });
      await nav.getByRole("link", { name: "Bed board" }).click();
      await expect(page.getByRole("heading", { level: 1, name: "Bed board" })).toBeVisible();
      await expect(nav.getByRole("link", { name: "Bed board" })).toBeHidden();
      // Let the board's per-ward requests finish before the next sign-in clears the cookies under them.
      await page.waitForLoadState("networkidle");
    }
  });
}
