import AxeBuilder from "@axe-core/playwright";
import { expect, type Page } from "@playwright/test";

/** Mirrors the backend contract (backend/openapi.json). Test data only. */
export const systemInfo = {
  version: "0.1.0-SNAPSHOT",
  dataDir: "/Users/test/.codementor/data",
  databaseUrlRedacted: "jdbc:postgresql://localhost:5432/codementor",
  postgresVersion: "17.12",
  pgvectorVersion: "0.8.7",
  javaVersion: "21.0.13",
  telemetry: false,
  networkDestinations: [],
};

export async function mockBackendUp(page: Page) {
  await page.route("**/api/v1/system/info", (route) => route.fulfill({ json: systemInfo }));
}

export async function mockBackendDown(page: Page) {
  await page.route("**/api/v1/system/info", (route) => route.abort("connectionrefused"));
}

/** Full WCAG 2.1 AA scan in a real browser, including colour contrast. */
export async function expectAccessible(page: Page) {
  const results = await new AxeBuilder({ page })
    .withTags(["wcag2a", "wcag2aa", "wcag21a", "wcag21aa"])
    .analyze();
  expect(
    results.violations.map((v) => `${v.id}: ${v.nodes.map((n) => n.target.join(" ")).join(", ")}`),
  ).toEqual([]);
}
