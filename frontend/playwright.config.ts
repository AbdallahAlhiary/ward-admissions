import { defineConfig, devices } from "@playwright/test";

// Journeys through the real API: scripts/web-e2e.sh starts PostgreSQL, the API and `vite preview` first.
// They share one database and run one at a time; each creates the patients it works with.
const wanted = (process.env.E2E_BROWSERS ?? "chromium").split(/[ ,]+/);
const chromiumPath = process.env.PLAYWRIGHT_CHROMIUM_PATH;

const projects = [
  {
    name: "chromium",
    use: { ...devices["Desktop Chrome"], ...(chromiumPath ? { launchOptions: { executablePath: chromiumPath } } : {}) },
  },
  { name: "firefox", use: { ...devices["Desktop Firefox"] } },
  { name: "webkit", use: { ...devices["Desktop Safari"] } },
].filter((p) => wanted.includes(p.name));

export default defineConfig({
  testDir: "e2e",
  workers: 1,
  forbidOnly: !!process.env.CI,
  reporter: process.env.CI ? "github" : "list",
  timeout: 60_000,
  expect: { timeout: 10_000 },
  use: {
    baseURL: process.env.WEB_URL ?? "http://localhost:4173",
    trace: "retain-on-failure",
    timezoneId: "Asia/Amman",
    locale: "en-GB",
  },
  projects,
});
