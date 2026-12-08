import { defineConfig, devices } from "@playwright/test";
import { settings } from "./support/settings";

// Browser tests of the key journeys, run against a stack that is already up
// (`docker compose up -d` locally, staging in the pipeline). See README.md.

const ci = Boolean(process.env.CI);

export default defineConfig({
  testDir: "./specs",
  // The journeys share one backend and its per-address limits on sign-in: one at a time.
  workers: 1,
  fullyParallel: false,
  forbidOnly: ci,
  retries: ci ? 1 : 0,
  timeout: 120_000,
  expect: { timeout: 15_000 },
  globalSetup: "./global-setup.ts",
  globalTeardown: "./global-teardown.ts",
  outputDir: "./results/artifacts",
  reporter: [
    ["list"],
    ["html", { outputFolder: "./results/report", open: "never" }],
    ["junit", { outputFile: "./results/junit.xml" }],
  ],
  use: {
    baseURL: settings.baseUrl,
    locale: "en-IN",
    timezoneId: "Asia/Kolkata",
    trace: "retain-on-failure",
    screenshot: "only-on-failure",
  },
  projects: [{ name: "chromium", use: { ...devices["Desktop Chrome"] } }],
});
