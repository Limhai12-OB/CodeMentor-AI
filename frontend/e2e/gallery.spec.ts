import { expect, test } from "@playwright/test";
import { expectAccessible, mockBackendUp } from "./fixtures";

/**
 * Component gallery in both themes (P1-21): accessibility scan with real colour contrast, plus
 * full-page screenshots attached to the report for design review.
 */
for (const theme of ["dark", "light"] as const) {
  test(`gallery is accessible in the ${theme} theme`, async ({ page }, testInfo) => {
    test.skip(testInfo.project.name !== "desktop-1280", "screenshots at the design target only");
    await mockBackendUp(page);
    await page.addInitScript((t) => window.localStorage.setItem("cm.theme", t), theme);
    await page.goto("/dev/gallery");
    await expect(page.locator("html")).toHaveClass(new RegExp(theme));
    await expect(page.getByRole("heading", { name: "Component gallery" })).toBeVisible();
    await expectAccessible(page);
    await testInfo.attach(`gallery-${theme}`, {
      body: await page.screenshot({ fullPage: true }),
      contentType: "image/png",
    });
  });
}
