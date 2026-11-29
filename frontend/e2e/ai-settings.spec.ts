import { expect, test } from "@playwright/test";
import { expectAccessible, mockBackendUp } from "./fixtures";

/** S9 / S9a / S0 in a real browser at all three viewports (layout, keyboard, WCAG 2.1 AA). */
test.describe("AI settings and status", () => {
  test("AI & models page shows every section and passes axe", async ({ page }) => {
    await mockBackendUp(page);
    await page.goto("/settings/ai");
    await expect(page.getByRole("heading", { level: 1, name: "AI & models" })).toBeVisible();
    for (const section of [
      "Ollama connection",
      "Installed models",
      "Model routing",
      "Health check",
      "Resources",
      "Loaded now",
    ]) {
      await expect(page.getByRole("region", { name: section })).toBeVisible();
    }
    await expect(page.getByLabel("Model for Explanations")).toHaveValue("qwen3:4b");
    await expect(page.getByRole("link", { name: "AI & models" })).toHaveAttribute(
      "aria-current",
      "page",
    );
    await expectAccessible(page);
  });

  test("top-bar AI status opens with the keyboard", async ({ page }) => {
    await mockBackendUp(page);
    await page.goto("/");
    const pill = page.getByRole("button", { name: /AI ready/ });
    await pill.focus();
    await page.keyboard.press("Enter");
    const popover = page.getByRole("dialog", { name: "AI status" });
    await expect(popover).toContainText("Ollama 0.40.11");
    await expect(popover.getByRole("link", { name: "Open AI settings" })).toBeVisible();
    await expectAccessible(page);
    await page.keyboard.press("Escape");
    await expect(popover).toBeHidden();
    await expect(pill).toBeFocused();
  });

  test("a non-local Ollama shows a persistent warning banner", async ({ page }) => {
    await mockBackendUp(page, { isLoopback: false, baseUrl: "http://192.168.1.20:11434" });
    await page.goto("/");
    await expect(
      page.getByRole("alert").filter({ hasText: "AI requests leave this computer" }),
    ).toContainText("Code and prompts are sent to Ollama at http://192.168.1.20:11434");
    await expectAccessible(page);
  });

  test("privacy page lists real facts and passes axe", async ({ page }) => {
    await mockBackendUp(page);
    await page.goto("/settings/privacy");
    await expect(page.getByRole("heading", { level: 1, name: "Privacy & data" })).toBeVisible();
    await expect(page.getByRole("heading", { name: "No telemetry" })).toBeVisible();
    await expectAccessible(page);
  });
});
