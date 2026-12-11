/// <reference types="vitest/config" />
import react from "@vitejs/plugin-react";
import { defineConfig } from "vite";
import { thirdPartyLicenses } from "./scripts/third-party-licenses";

const api = process.env.API_ORIGIN ?? "http://localhost:8080";

export default defineConfig({
  plugins: [react(), thirdPartyLicenses()],
  server: {
    proxy: { "/api": api, "/actuator": api },
  },
  preview: {
    proxy: { "/api": api },
  },
  test: {
    environment: "jsdom",
    setupFiles: ["src/test-setup.ts"],
    include: ["src/**/*.test.{ts,tsx}", "proxy/**/*.test.ts"],
  },
});
