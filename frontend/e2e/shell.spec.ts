import { expect, test } from "@playwright/test";
import { expectAccessible, mockBackendDown, mockBackendUp } from "./fixtures";

test.describe("app shell", () => {
  test.beforeEach(async ({ page }) => {
    await mockBackendUp(page);
  });

  test("dashboard renders real backend facts in the dark theme by default", async ({ page }) => {
    await page.goto("/");
    await expect(page.locator("html")).toHaveClass(/dark/);
    await expect(page.getByRole("heading", { level: 1 })).toBeVisible();
    await expect(page.getByText("pgvector 0.8.7")).toBeVisible();
    await expect(page.getByText("No telemetry or analytics are collected.")).toBeVisible();
    await expectAccessible(page);
  });

  test("sidebar adapts to the viewport", async ({ page }, testInfo) => {
    await page.goto("/");
    const sidebar = page.getByRole("complementary", { name: "Primary" });
    const width = page.viewportSize()!.width;
    if (width >= 1280) {
      await expect(sidebar).toHaveAttribute("data-rail", "false");
      await expect(sidebar.getByText("Dashboard")).toBeVisible();
      await page.getByRole("button", { name: "Collapse sidebar" }).click();
      await expect(sidebar).toHaveAttribute("data-rail", "true");
      await page.reload();
      await expect(sidebar).toHaveAttribute("data-rail", "true");
    } else if (width >= 1024) {
      await expect(sidebar).toHaveAttribute("data-rail", "true");
      // Labels are hidden in the rail; keyboard focus reveals the tooltip label.
      await sidebar.getByRole("link", { name: "Settings" }).focus();
      await expect(page.getByRole("tooltip")).toContainText("Settings");
    } else {
      await expect(sidebar).toBeHidden();
      await page.getByRole("button", { name: "Open navigation" }).click();
      const drawer = page.getByRole("dialog");
      await drawer.getByRole("link", { name: "Settings" }).click();
      await expect(page).toHaveURL(/\/settings\/ai$/);
      await expect(drawer).toBeHidden();
    }
    testInfo.annotations.push({ type: "viewport", description: String(width) });
  });

  test("theme choice applies immediately and persists across reloads", async ({ page }) => {
    await page.goto("/settings/appearance");
    await expect(page.getByRole("heading", { name: "Appearance", level: 1 })).toBeVisible();
    await page.getByRole("radio", { name: /light/i }).check();
    await expect(page.locator("html")).toHaveClass(/light/);
    await page.reload();
    await expect(page.locator("html")).toHaveClass(/light/);
    await expectAccessible(page);
  });

  test("skip link moves keyboard focus to the main content", async ({ page }) => {
    await page.goto("/");
    await page.getByText("pgvector 0.8.7").waitFor();
    // Headless Chromium focuses the document itself on the first Tab; skip past that.
    await page.keyboard.press("Tab");
    if (await page.evaluate(() => document.activeElement === document.body)) {
      await page.keyboard.press("Tab");
    }
    const skip = page.getByRole("link", { name: "Skip to main content" });
    await expect(skip).toBeFocused();
    await page.keyboard.press("Enter");
    await expect(page.locator("#main-content")).toBeFocused();
  });

  test("navigating moves focus to the new page heading", async ({ page }) => {
    await page.goto("/");
    const width = page.viewportSize()!.width;
    if (width < 1024) {
      await page.getByRole("button", { name: "Open navigation" }).click();
      await page.getByRole("dialog").getByRole("link", { name: "Settings" }).click();
    } else {
      await page
        .getByRole("complementary", { name: "Primary" })
        .getByRole("link", { name: "Settings" })
        .click();
    }
    await expect(page.getByRole("heading", { name: "AI & models", level: 1 })).toBeFocused();
    await expect(page.getByRole("navigation", { name: "Breadcrumb" })).toContainText("Settings");
  });

  test("Settings › About explains what analysis can and can't detect (P10-14)", async ({
    page,
  }) => {
    await page.goto("/settings/about");
    await expect(page.getByRole("heading", { name: "About", level: 1 })).toBeVisible();
    await expect(page.getByRole("heading", { name: "About analysis" })).toBeVisible();
    await expect(page.getByRole("navigation", { name: "Breadcrumb" })).toContainText("About");
    await expectAccessible(page);
  });

  test("unknown routes show a helpful not-found page", async ({ page }) => {
    await page.goto("/does-not-exist");
    await expect(page.getByRole("heading", { name: "This page doesn't exist" })).toBeVisible();
    await page.getByRole("link", { name: "Go to the dashboard" }).click();
    await expect(page).toHaveURL(/\/$/);
  });
});

test("backend-unreachable banner appears and the app stays usable (E23)", async ({ page }) => {
  await mockBackendDown(page);
  await page.goto("/");
  await expect(
    page.getByRole("alert").filter({ hasText: "Can't reach the CodeMentor backend" }).first(),
  ).toBeVisible();
  await expect(page.getByRole("button", { name: /retry now/i })).toBeVisible();
  await page.goto("/settings/appearance");
  await expect(page.getByRole("heading", { name: "Appearance", level: 1 })).toBeVisible();
});
