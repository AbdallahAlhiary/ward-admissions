import { expect, test } from "@playwright/test";

test("app shell loads and reports the server state", async ({ page }) => {
  await page.goto("/");

  await expect(page.getByRole("heading", { name: "Ward Admissions" })).toBeVisible();
  await expect(page.getByText(/fictional data/i)).toBeVisible();
  // No API runs behind `vite preview` here, so its proxy answers 502, the same
  // response the hosting proxy gives while a sleeping server boots.
  await expect(page.getByRole("status")).toHaveText(/Starting the server/);
});
