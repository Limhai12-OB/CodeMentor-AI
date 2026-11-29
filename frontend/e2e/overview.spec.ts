import { expect, test } from "@playwright/test";
import { expectAccessible, mockBackendUp } from "./fixtures";

/** S3 Overview with the real React Flow graph: layout, module drawer, accessibility (mocked API). */

const ID = "0190a000-0000-7000-8000-0000000000bb";
const BASE = "petshop/src/main/java/com/acme/petshop/";
const mod = (id: string, label: string, layer: string, files: number) => ({
  id,
  key: `com.acme.petshop.${label}`,
  label,
  layer,
  fileCount: files,
  loc: files * 30,
  fanIn: 1,
  fanOut: 1,
  centrality: 0.2,
});

test.beforeEach(async ({ page }) => {
  await mockBackendUp(page);
  await page.route(`**/api/v1/projects/${ID}`, (r) =>
    r.fulfill({
      json: {
        id: ID,
        name: "petshop",
        sourceType: "ZIP",
        status: "READY",
        source: {
          archiveSha256: null,
          commitSha: null,
          originalFilename: "petshop.zip",
          ref: null,
          url: null,
        },
        sizeBytes: 20000,
        diskUsageBytes: 40000,
        createdAt: "2026-11-29T10:00:00Z",
        lastOpenedAt: null,
        analyzedAt: "2026-11-29T10:00:30Z",
        analysisRecommended: false,
        languages: [{ language: "java", files: 22, loc: 700 }],
        counts: {
          files: 25,
          sourceFiles: 22,
          ignored: 2,
          sensitive: 1,
          binary: 0,
          withDiagnostics: 1,
        },
        focusPaths: [],
        activeJob: null,
      },
    }),
  );
  await page.route(`**/api/v1/projects/${ID}/opened`, (r) => r.fulfill({ status: 204 }));
  await page.route(`**/api/v1/projects/${ID}/modules/m-svc/files`, (r) =>
    r.fulfill({
      json: [
        {
          fileId: "f1",
          path: `${BASE}service/PetService.java`,
          language: "java",
          role: "SOURCE",
          loc: 30,
        },
      ],
    }),
  );
  await page.route(`**/api/v1/projects/${ID}/overview`, (r) =>
    r.fulfill({
      json: {
        technologies: [
          {
            name: "Spring Boot",
            category: "FRAMEWORK",
            version: "3.4.1",
            confidence: "HIGH",
            evidence: [{ fileId: "p", path: "petshop/pom.xml", line: 6, detail: null }],
          },
        ],
        structure: [
          {
            path: "petshop/src",
            directory: true,
            role: "SOURCE",
            files: 23,
            loc: 700,
            languages: ["java"],
            ignoredFiles: 0,
            sensitiveFiles: 0,
          },
        ],
        modules: {
          nodes: [
            mod("m-web", "web", "CONTROLLER", 4),
            mod("m-svc", "service", "SERVICE", 4),
            mod("m-repo", "repository", "REPOSITORY", 3),
            mod("m-model", "model", "ENTITY", 5),
          ],
          edges: [
            { from: "m-web", to: "m-svc", weight: 13 },
            { from: "m-svc", to: "m-repo", weight: 11 },
            { from: "m-repo", to: "m-model", weight: 6 },
          ],
        },
        entryPoints: [],
        routesCount: 0,
        routes: [],
        keyComponents: [],
        status: {
          projectStatus: "READY",
          activeJob: null,
          analysis: {
            state: "DONE",
            analyzedAt: "2026-11-29T10:00:00Z",
            analyzerVersion: "java-1",
            files: { parsed: 22, partial: 1, failed: 0, timeout: 0, skipped: 0 },
          },
          index: {
            state: "READY",
            versionId: "v1",
            embeddingModel: "bge-m3:latest",
            embeddingDim: 1024,
            chunksTotal: 25,
            chunksEmbedded: 25,
            semanticAvailable: true,
            semanticCoverage: 1,
            indexedFiles: 23,
            ignoredFiles: 2,
            sensitiveFiles: 1,
            lastIndexedAt: "2026-11-29T10:01:00Z",
          },
          diagnostics: { errors: 0, warnings: 1, byCode: [{ code: "PARSE_ERROR", count: 1 }] },
        },
        complexity: {
          largestFiles: [],
          longestMethods: [],
          mostComplexMethods: [],
          highestFanIn: [],
        },
      },
    }),
  );
});

test("overview renders the module graph and opens a module's files", async ({ page }) => {
  await page.goto(`/projects/${ID}`);
  await expect(page.getByRole("heading", { level: 1, name: "petshop" })).toBeVisible();
  const graph = page.getByTestId("module-graph");
  await expect(graph.getByRole("button", { name: /^service Services · 4 files/ })).toBeVisible();
  await expect(graph.locator(".react-flow__edge")).toHaveCount(3);
  await expectAccessible(page);

  await graph.getByRole("button", { name: /^service Services/ }).click();
  const drawer = page.getByRole("dialog");
  await expect(drawer.getByRole("link", { name: "PetService.java" })).toBeVisible();
  await page.keyboard.press("Escape");

  await page.getByRole("button", { name: "Layers" }).click();
  await expect(page.getByRole("heading", { level: 3, name: "Repositories" })).toBeVisible();
  await expectAccessible(page);
});
