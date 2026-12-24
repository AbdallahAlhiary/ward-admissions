import { expect, otherUser, pickBed, registerPatient, signIn, sql, test, uniqueName } from "./support";

const freeMedBeds = () =>
  sql(
    "select b.label from bed b join ward w on w.id = b.ward_id where w.code = 'MED' and b.status = 'IN_SERVICE' " +
      "and not exists (select 1 from bed_stay s where s.bed_id = b.id and s.ended_at is null) order by b.label",
  ).split("\n");

test.describe("two people at once", () => {
  test.use({ allowHttp: [409] });

  test("two doctors confirming the same bed: one admission is saved, the other is told and offered another bed", async ({ page, browser }) => {
    await signIn(page, "doctor");
    const first = await registerPatient(page, { given: uniqueName("Sami"), family: "Haddad", sex: "MALE" });
    const second = await registerPatient(page, { given: uniqueName("Maha"), family: "Rifai" });
    const bed = freeMedBeds()[0]!;

    const colleague = await otherUser(browser, "doctor");
    // Both reach the review step for the same bed before either confirms.
    for (const [p, patient] of [
      [page, first],
      [colleague.page, second],
    ] as const) {
      await p.goto(`/admit?patient=${patient}`);
      await pickBed(p, bed);
      await p.getByRole("button", { name: "Continue" }).click();
      await p.getByLabel("Reason for admission").fill("Chest pain for assessment");
      await p.getByRole("button", { name: "Review" }).click();
    }
    await colleague.page.getByRole("button", { name: "Confirm admission" }).click();
    await expect(colleague.page).toHaveURL(/\/admissions\//);

    await page.getByRole("button", { name: "Confirm admission" }).click();
    await expect(page.getByRole("alert")).toContainText(new RegExp(`${bed}|occupied`, "i"));
    await expect(page).toHaveURL(/\/admit/);
    await page.getByRole("button", { name: "Choose another bed" }).click();
    await expect(page.getByRole("radio", { name: new RegExp(`^${bed}\\b`) })).toHaveCount(0);
    await page.getByRole("button", { name: "Continue" }).click();
    await page.getByLabel("Reason for admission").fill("Chest pain for assessment");
    await page.getByRole("button", { name: "Review" }).click();
    await page.getByRole("button", { name: "Confirm admission" }).click();
    await expect(page).toHaveURL(/\/admissions\//);

    expect(sql(`select count(*) from bed_stay s join bed b on b.id = s.bed_id where b.label = '${bed}' and s.ended_at is null`)).toBe("1");
    await colleague.close();
  });

  test("a change made on an out-of-date screen is refused and the screen offers to reload", async ({ page, browser }) => {
    await signIn(page, "doctor");
    const patient = await registerPatient(page, { given: uniqueName("Laila"), family: "Abbas" });
    await page.goto(`/admit?patient=${patient}`);
    await page.getByRole("button", { name: "Continue" }).click();
    await page.getByLabel("Reason for admission").fill("Chest pain for assessment");
    await page.getByRole("button", { name: "Review" }).click();
    await page.getByRole("button", { name: "Confirm admission" }).click();
    await expect(page).toHaveURL(/\/admissions\//);
    const admission = page.url();

    // A colleague changes the planned discharge while this page is open.
    const later = new Date(Date.now() + 12 * 86_400_000);
    const colleague = await otherUser(browser, "doctor");
    await colleague.page.goto(admission);
    await colleague.page.getByRole("button", { name: "Change date" }).click();
    const other = colleague.page.getByRole("dialog");
    await other.getByLabel("Planned discharge date").fill(later.toISOString().slice(0, 10));
    await other.getByRole("button", { name: "Save date" }).click();
    await expect(other).toBeHidden();
    await colleague.close();

    // This page still holds the old version; transferring from it is refused, not applied over the change.
    await page.getByRole("button", { name: "Transfer" }).click();
    const dialog = page.getByRole("dialog");
    const ward = dialog.getByLabel("Ward");
    await ward.selectOption((await ward.locator("option", { hasText: "General Surgery" }).getAttribute("value"))!);
    await dialog.getByLabel("Reason").fill("Closer observation");
    await dialog.getByRole("button", { name: "Transfer" }).click();
    await expect(dialog.getByRole("alert")).toContainText(/changed|someone else|reload/i);
    await dialog.getByRole("button", { name: /Reload/ }).click();
    const shown = new Intl.DateTimeFormat("en-GB", { day: "numeric", month: "short", year: "numeric" }).format(later);
    await expect(page.getByText(shown, { exact: true })).toBeVisible();
    await expect(page.getByText(/MED · bed/).first()).toBeVisible();
  });

  test("the same patient cannot be admitted twice", async ({ page, browser }) => {
    await signIn(page, "doctor");
    const patient = await registerPatient(page, { given: uniqueName("Yousef"), family: "Kanaan", sex: "MALE" });
    const colleague = await otherUser(browser, "doctor");
    for (const p of [page, colleague.page]) {
      await p.goto(`/admit?patient=${patient}`);
      // The doctor's own ward can be full at some hours of the seeded demo day; take the ward with most free beds.
      const ward = p.getByLabel("Ward");
      await expect(ward).toContainText("beds available");
      const options = await ward.evaluate((select: HTMLSelectElement) => [...select.options].map((o) => o.text));
      const freest = options
        .map((text) => ({ text, free: Number(/: (\d+) of/.exec(text)?.[1] ?? 0) }))
        .sort((a, b) => b.free - a.free)[0]!;
      await ward.selectOption({ label: freest.text });
      await p.getByRole("button", { name: "Continue" }).click();
      await p.getByLabel("Reason for admission").fill("Chest pain for assessment");
      await p.getByRole("button", { name: "Review" }).click();
    }
    await colleague.page.getByRole("button", { name: "Confirm admission" }).click();
    await expect(colleague.page).toHaveURL(/\/admissions\//);
    await colleague.close();

    await page.getByRole("button", { name: "Confirm admission" }).click();
    await expect(page.getByRole("alert")).toContainText(/already/i);
    await page.getByRole("link", { name: "Open the patient's record" }).click();
    await expect(page.getByRole("heading", { name: "Current admission" })).toBeVisible();
  });
});
