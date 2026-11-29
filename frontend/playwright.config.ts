import { defineConfig, devices } from "@playwright/test";

// PLAYWRIGHT_PORT=3000 reuses a running `pnpm dev` (the backend allows CORS from :3000 only).
const PORT = Number(process.env.PLAYWRIGHT_PORT ?? 3100);

/**
 * E2E tests for the shell and layout (TESTING_STRATEGY.md §9.3). Backend calls are intercepted per
 * test with page.route, so these tests are deterministic and don't need the backend running.
 * Viewports follow the design targets (UX_SPECIFICATION.md §8).
 */
export default defineConfig({
  testDir: "./e2e",
  fullyParallel: true,
  forbidOnly: !!process.env.CI,
  retries: process.env.CI ? 1 : 0,
  reporter: process.env.CI ? [["github"], ["html", { open: "never" }]] : "list",
  use: {
    baseURL: `http://127.0.0.1:${PORT}`,
    trace: "retain-on-failure",
    colorScheme: "dark",
  },
  projects: [
    {
      name: "desktop-1280",
      use: { ...devices["Desktop Chrome"], viewport: { width: 1280, height: 720 } },
    },
    {
      name: "laptop-1024",
      use: { ...devices["Desktop Chrome"], viewport: { width: 1024, height: 768 } },
    },
    {
      name: "tablet-768",
      use: { ...devices["Desktop Chrome"], viewport: { width: 768, height: 1024 } },
    },
  ],
  webServer: {
    command: `pnpm exec next dev -H 127.0.0.1 -p ${PORT}`,
    url: `http://127.0.0.1:${PORT}`,
    reuseExistingServer: !process.env.CI,
    timeout: 120_000,
  },
});
