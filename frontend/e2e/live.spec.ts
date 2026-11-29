import { expect, test } from "@playwright/test";
import { expectAccessible } from "./fixtures";

/**
 * Live smoke test against a running stack (no mocks): frontend on CODEMENTOR_LIVE_URL talking to
 * the real backend and database. Skipped unless CODEMENTOR_LIVE_URL is set, e.g.
 *   CODEMENTOR_LIVE_URL=http://127.0.0.1:3000 pnpm exec playwright test e2e/live.spec.ts --project=desktop-1280
 */
const liveUrl = process.env.CODEMENTOR_LIVE_URL;

test.describe("live stack", () => {
  test.skip(!liveUrl, "set CODEMENTOR_LIVE_URL to run against a running stack");
  test.use({ baseURL: liveUrl });

  test("dashboard shows facts reported by the real backend", async ({ page }) => {
    const requests: string[] = [];
    page.on("request", (r) => requests.push(new URL(r.url()).host));
    await page.goto("/");
    await expect(page.getByText(/^pgvector 0\.8\./)).toBeVisible();
    await expect(page.getByText("Backend connected").first()).toBeVisible();
    await expect(page.getByText("No telemetry or analytics are collected.")).toBeVisible();
    // Local-first: the browser only talks to this app and the local backend.
    const hosts = new Set(requests);
    const allowed = new Set([new URL(liveUrl!).host, "localhost:8080", "127.0.0.1:8080"]);
    expect([...hosts].filter((h) => !allowed.has(h))).toEqual([]);
    await expectAccessible(page);
  });
});
