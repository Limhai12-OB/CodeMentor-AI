import { expect, test } from "@playwright/test";
import { expectAccessible, mockBackendUp } from "./fixtures";

/** S2 Import and S1a My Projects layout + accessibility at all three viewports (mocked API). */
test.describe("import and projects", () => {
  test.beforeEach(async ({ page }) => {
    await mockBackendUp(page);
  });

  test("import page: tabs, dropzone, privacy card", async ({ page }) => {
    await page.goto("/import");
    await expect(page.getByRole("heading", { level: 1, name: "Import a project" })).toBeVisible();
    await expect(page.getByText("Drop a .zip here or")).toBeVisible();
    await expect(page.getByRole("complementary", { name: "Privacy" })).toContainText(
      "Your code stays on this computer",
    );
    await page.getByRole("tab", { name: /GitHub URL/ }).click();
    await page.getByLabel("Repository URL").fill("http://github.com/a/b");
    await expect(page.getByText(/Use the form https:\/\/github.com/)).toBeVisible();
    await expectAccessible(page);
  });

  test("my projects: empty state links to import", async ({ page }) => {
    await page.goto("/projects");
    await expect(page.getByText("Import your first project")).toBeVisible();
    await expectAccessible(page);
  });
});
