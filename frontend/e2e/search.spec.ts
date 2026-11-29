import { expect, test, type Page } from "@playwright/test";
import { expectAccessible, mockBackendUp } from "./fixtures";

/** S5a Search: layout, keyboard flow, preview → Files, accessibility at all viewports (mocked API). */

const ID = "0190a000-0000-7000-8000-0000000000aa";
const BASE = "petshop/src/main/java/com/acme/petshop/";
const code = (name: string) =>
  [
    "package com.acme.petshop.service;",
    "",
    `/** ${name}. */`,
    "@Service",
    `public class ${name} {`,
    "  private final PetRepository pets;",
    "",
    "  public List<Pet> petsOf(Long ownerId) {",
    "    owners.find(ownerId);",
    "    return pets.findByOwnerId(ownerId);",
    "  }",
    "}",
  ].join("\n");

async function mockProject(page: Page, opts: { coverage?: number } = {}) {
  await mockBackendUp(page);
  await page.route(`**/api/v1/projects/${ID}`, (r) =>
    r.fulfill({
      json: {
        id: ID,
        name: "petshop",
        sourceType: "ZIP",
        status: "READY",
        sourceUrl: null,
        commitSha: null,
        sizeBytes: 1000,
        diskUsageBytes: 4096,
        createdAt: "2026-11-29T10:00:00Z",
        lastOpenedAt: null,
        languages: [{ language: "java", files: 20, loc: 900 }],
        counts: { files: 25, sourceFiles: 21, ignored: 0, sensitive: 1 },
        focusPaths: [],
        activeJob: null,
      },
    }),
  );
  await page.route(`**/api/v1/projects/${ID}/opened`, (r) => r.fulfill({ status: 204 }));
  const coverage = opts.coverage ?? 1;
  await page.route(`**/api/v1/projects/${ID}/analysis/status`, (r) =>
    r.fulfill({
      json: {
        projectStatus: "READY",
        activeJob: coverage < 1 ? { id: "j1", type: "REINDEX", status: "RUNNING" } : null,
        analysis: {
          state: "DONE",
          analyzedAt: "2026-11-29T10:00:00Z",
          analyzerVersion: "java-1",
          files: { parsed: 20, partial: 1, failed: 0, timeout: 0, skipped: 0 },
        },
        index: {
          state: coverage < 1 ? "BUILDING" : "READY",
          versionId: "v1",
          embeddingModel: "bge-m3:latest",
          embeddingDim: 1024,
          chunksTotal: 25,
          chunksEmbedded: Math.round(25 * coverage),
          semanticAvailable: coverage > 0,
          semanticCoverage: coverage,
          indexedFiles: 23,
          ignoredFiles: 0,
          sensitiveFiles: 1,
          lastIndexedAt: null,
        },
        diagnostics: { errors: 0, warnings: 1, byCode: [{ code: "PARSE_ERROR", count: 1 }] },
      },
    }),
  );
  await page.route(`**/api/v1/projects/${ID}/search`, (r) =>
    r.fulfill({
      json: {
        items: ["PetService", "OwnerService"].map((name, i) => ({
          chunkId: `c${i}`,
          fileId: `f${i}`,
          path: `${BASE}service/${name}.java`,
          startLine: 8,
          endLine: 11,
          symbol: { id: `s${i}`, name, kind: "CLASS" },
          language: "java",
          snippet: code(name).split("\n").slice(7, 11).join("\n"),
          highlights: [{ line: 8, startCol: 20, endCol: 24 }],
          score: 0.03 - i * 0.01,
          matchType: i === 0 ? "SYMBOL" : "BOTH",
        })),
        page: 0,
        size: 20,
        totalItems: 2,
        totalPages: 1,
        effectiveMode: "HYBRID",
        semanticCoverage: coverage,
      },
    }),
  );
  await page.route(`**/api/v1/projects/${ID}/files/content?*`, (r) => {
    const path = new URL(r.request().url()).searchParams.get("path") ?? "";
    const name = path.split("/").pop()!.replace(".java", "");
    return r.fulfill({
      json: {
        fileId: "f",
        path,
        language: "java",
        lineCount: 12,
        sizeBytes: 300,
        sha256: "a".repeat(64),
        sensitive: false,
        sensitiveReason: null,
        binary: false,
        tooLarge: false,
        ignored: null,
        encoding: "UTF-8",
        content: code(name),
        maskedRanges: [],
        diagnostics: [],
      },
    });
  });
  await page.route(`**/api/v1/projects/${ID}/files/tree?*`, (r) => r.fulfill({ json: [] }));
}

test.describe("search", () => {
  test("results, keyboard selection, preview and open in Files", async ({ page }) => {
    await mockProject(page);
    await page.goto(`/projects/${ID}/search?q=petsOf`);
    await expect(page.getByRole("heading", { level: 1, name: "Search petshop" })).toBeVisible();
    const list = page.getByRole("listbox", { name: "Results" });
    await expect(list.getByRole("option")).toHaveCount(2);
    await expect(list.getByRole("option").first()).toContainText("Symbol");
    await expect(
      page.getByLabel(/Content of .*PetService\.java, lines 8 to 11 marked/),
    ).toBeVisible();

    await list.focus();
    await page.keyboard.press("ArrowDown");
    await expect(list.getByRole("option").nth(1)).toHaveAttribute("aria-selected", "true");
    await expect(page.getByLabel(/Content of .*OwnerService\.java/)).toBeVisible();
    await expectAccessible(page);

    await page.getByRole("link", { name: /Open in Files/ }).click();
    await expect(page).toHaveURL(
      new RegExp(`/projects/${ID}/files\\?path=.*OwnerService\\.java&from=8&to=11`),
    );
    await expect(
      page
        .getByRole("region", { name: "File viewer" })
        .getByLabel(/Content of .*OwnerService\.java, lines 8 to 11 marked/),
    ).toBeVisible();
    await expect(
      page
        .getByRole("navigation", { name: "Project sections" })
        .getByRole("link", { name: "Files" }),
    ).toHaveAttribute("aria-current", "page");
  });

  test("banner while the semantic index is being built", async ({ page }) => {
    await mockProject(page, { coverage: 0.64 });
    await page.goto(`/projects/${ID}/search?q=pets&mode=SEMANTIC`);
    await expect(
      page.getByText("Semantic search is 64% ready. Keyword results are shown for the rest."),
    ).toBeVisible();
    await expect(page.getByRole("button", { name: "Semantic", pressed: true })).toBeVisible();
    await expectAccessible(page);
  });
});
