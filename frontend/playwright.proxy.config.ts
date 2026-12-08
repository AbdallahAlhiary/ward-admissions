import { defineConfig, devices } from "@playwright/test";

// The proxy tests need the API and `wrangler pages dev` running first; scripts/proxy-e2e.sh starts both.
// Firefox and WebKit run when their Playwright builds are installed (`npx playwright install firefox webkit`);
// PROXY_E2E_BROWSERS picks which, for machines that only have some of them.
const wanted = (process.env.PROXY_E2E_BROWSERS ?? "chromium,firefox,webkit").split(/[ ,]+/);

const projects = [
  {
    name: "chromium",
    use: {
      ...devices["Desktop Chrome"],
      ...(process.env.PLAYWRIGHT_CHROMIUM_PATH
        ? { launchOptions: { executablePath: process.env.PLAYWRIGHT_CHROMIUM_PATH } }
        : {}),
    },
  },
  { name: "firefox", use: { ...devices["Desktop Firefox"] } },
  { name: "webkit", use: { ...devices["Desktop Safari"] } },
].filter((p) => wanted.includes(p.name));

export default defineConfig({
  testDir: "e2e-proxy",
  workers: 1,
  reporter: "list",
  timeout: 60_000,
  use: {
    baseURL: process.env.PAGES_URL ?? "https://ward-admissions.test:8788",
    // wrangler's local HTTPS uses a self-signed certificate.
    ignoreHTTPSErrors: true,
    timezoneId: "Asia/Amman",
    locale: "en-GB",
    trace: "retain-on-failure",
  },
  projects,
});
