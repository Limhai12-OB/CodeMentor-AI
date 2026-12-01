import { expect, test } from "@playwright/test";
import { expectAccessible } from "./fixtures";

/**
 * Live smoke test against a running stack (no mocks): frontend on CODEMENTOR_LIVE_URL talking to
 * the real backend and database. Skipped unless CODEMENTOR_LIVE_URL is set, e.g.
 *   PLAYWRIGHT_PORT=3000 CODEMENTOR_LIVE_URL=http://127.0.0.1:3000 pnpm exec playwright test e2e/live.spec.ts --project=desktop-1280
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

  test("AI settings show the real local Ollama and its models", async ({ page }) => {
    await page.goto("/settings/ai");
    await expect(page.getByRole("button", { name: /AI ready/ })).toBeVisible({ timeout: 15_000 });
    const models = page.getByRole("region", { name: "Installed models" });
    await expect(models.getByText("bge-m3:latest")).toBeVisible();
    await expect(models.getByText("embedding · 1024 dims")).toBeVisible();
    await expect(page.getByLabel("Model for Embeddings")).toHaveValue("bge-m3:latest");
    await page
      .getByRole("region", { name: "Ollama connection" })
      .getByRole("button", { name: "Test connection" })
      .click();
    await expect(page.getByText(/Connected · Ollama \d/)).toBeVisible();
    await expectAccessible(page);
  });

  test("imports a ZIP and shows its files; a malicious ZIP fails with a clear reason", async ({
    page,
  }) => {
    await page.goto("/import");
    await page.locator('input[type="file"]').setInputFiles("e2e/archives/mini-petshop.zip");
    await page.getByLabel("Project name (optional)").fill(`e2e petshop ${Date.now()}`);
    await page.getByRole("button", { name: /Import (project|anyway)/ }).click();
    const open = page.getByRole("link", { name: "Open project", exact: true });
    await expect(open).toBeVisible({ timeout: 30_000 });
    await expect(page.getByText(/1 sensitive file detected/)).toBeVisible();
    await open.click();
    // Overview with real facts (AC-OV-01): analysis status and structure come from the backend.
    await expect(page.getByRole("heading", { level: 2, name: "Analysis status" })).toBeVisible();
    await expect(page.getByText("Analyzed", { exact: true })).toBeVisible({ timeout: 30_000 });
    await expectAccessible(page);
    await page
      .getByRole("navigation", { name: "Project sections" })
      .getByRole("link", { name: "Code" })
      .click();
    const tree = page.getByRole("tree", { name: "Project files" });
    await tree.getByRole("treeitem", { name: "mini-petshop", exact: true }).click();
    await tree.getByRole("treeitem", { name: ".env sensitive" }).click();
    await expect(page.getByText("Content hidden")).toBeVisible();
    await tree.getByRole("treeitem", { name: "src", exact: true }).click();
    await tree.getByRole("treeitem", { name: "main", exact: true }).click();
    await tree.getByRole("treeitem", { name: "java", exact: true }).click();
    await tree.getByRole("treeitem", { name: "com", exact: true }).click();
    await tree.getByRole("treeitem", { name: "acme", exact: true }).click();
    await tree.getByRole("treeitem", { name: "PetService.java", exact: true }).click();
    const code = page.locator(".monaco-editor .view-lines");
    await expect(code).toContainText("«masked:AWS_ACCESS_KEY»", { timeout: 20_000 });
    await expect(code).not.toContainText("AKIAIOSFODNN7EXAMPLE");
    await expectAccessible(page);

    // Search the imported project: the index is built during import (keyword works at once),
    // embeddings follow in the background with the real bge-m3.
    await page
      .getByRole("navigation", { name: "Project sections" })
      .getByRole("link", { name: "Search" })
      .click();
    await page.getByLabel("Search query").fill("PetService");
    await page.getByLabel("Search query").press("Enter");
    const results = page.getByRole("listbox", { name: "Results" });
    await expect(results.getByRole("option").first()).toContainText("PetService.java", {
      timeout: 30_000,
    });
    // The secret value never reaches the index.
    await expect(results).not.toContainText("AKIAIOSFODNN7EXAMPLE");
    await expectAccessible(page);

    await page.goto("/import");
    await page.locator('input[type="file"]').setInputFiles("e2e/archives/zip-slip.zip");
    await page.getByRole("button", { name: /Import (project|anyway)/ }).click();
    const alert = page.getByRole("alert").filter({ hasText: "Unsafe path in archive" });
    await expect(alert).toBeVisible({ timeout: 30_000 });
    await expect(alert).toContainText("Nothing from this archive was kept");
  });

  test("journey 4: explain with the real model, stop within 2 s, continue, open a citation (AC-DD-01/02/06)", async ({
    page,
  }) => {
    test.setTimeout(240_000);
    await page.goto("/import");
    await page.locator('input[type="file"]').setInputFiles("e2e/archives/mini-petshop.zip");
    await page.getByLabel("Project name (optional)").fill(`e2e explain ${Date.now()}`);
    await page.getByRole("button", { name: /Import (project|anyway)/ }).click();
    const open = page.getByRole("link", { name: "Open project", exact: true });
    await expect(open).toBeVisible({ timeout: 30_000 });
    await open.click();
    await expect(page.getByText("Analyzed", { exact: true })).toBeVisible({ timeout: 30_000 });
    const projectUrl = page.url();
    await page.goto(
      `${projectUrl.replace(/\/$/, "")}/code?path=${encodeURIComponent("mini-petshop/src/main/java/com/acme/PetService.java")}`,
    );
    await expect(page.locator(".monaco-editor .view-lines")).toContainText("class PetService", {
      timeout: 30_000,
    });

    const deepDive = page.getByRole("complementary", { name: "Deep Dive" });
    await deepDive.getByRole("button", { name: /^Explain/ }).click();
    // Stop as soon as the answer starts to appear.
    await expect(deepDive.getByText(/AI-generated/)).toBeVisible({ timeout: 120_000 });
    await expect(
      deepDive
        .locator("p")
        .filter({ hasText: /\w{3,}/ })
        // Status lines (Starting…, Loading … into memory…, Thinking…) aren't the answer.
        .filter({ hasNotText: /^(Starting|Loading|Thinking|Waiting)/ })
        .first(),
    ).toBeVisible({ timeout: 120_000 });
    const stopAt = Date.now();
    await deepDive.getByRole("button", { name: "Stop" }).click();
    await expect(deepDive.getByText("Stopped.")).toBeVisible({ timeout: 5_000 });
    const tookMs = Date.now() - stopAt;
    console.log(`Stop → stopped in ${tookMs} ms`);
    expect(tookMs).toBeLessThanOrEqual(2_000);

    // Continue generating (a fresh answer) and open a citation if the model cited one.
    await deepDive.getByRole("button", { name: "Continue generating" }).click();
    await expect(deepDive.getByRole("button", { name: /Regenerate/ })).toBeVisible({
      timeout: 180_000,
    });
    const chips = deepDive.getByRole("button", { name: /, source: / });
    const count = await chips.count();
    console.log(`citations shown: ${count}`);
    if (count > 0) {
      await chips.first().click();
      await expect(page).toHaveURL(/[?&]line=\d+/);
    }
    await expectAccessible(page);
  });
});
