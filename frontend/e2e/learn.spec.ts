import { expect, test } from "@playwright/test";
import { expectAccessible, mockBackendUp } from "./fixtures";

/** S4 Learn: onboarding form and Learning Map, accessibility at all viewports (mocked API). */

const ID = "0190a000-0000-7000-8000-0000000000cc";
const topic = (id: string, title: string, extra: Record<string, unknown> = {}) => ({
  id,
  moduleId: "m1",
  position: 0,
  title,
  difficulty: "BEGINNER",
  estMinutes: 10,
  optional: false,
  generalConcept: false,
  status: "NOT_STARTED",
  prerequisitesMet: true,
  recommended: false,
  prerequisiteIds: [],
  ...extra,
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
          originalFilename: "p.zip",
          ref: null,
          url: null,
        },
        sizeBytes: 1,
        diskUsageBytes: 1,
        createdAt: "2026-11-29T10:00:00Z",
        lastOpenedAt: null,
        analyzedAt: null,
        analysisRecommended: false,
        languages: [],
        counts: {
          files: 1,
          sourceFiles: 1,
          ignored: 0,
          sensitive: 0,
          binary: 0,
          withDiagnostics: 0,
        },
        focusPaths: [],
        activeJob: null,
      },
    }),
  );
  await page.route(`**/api/v1/projects/${ID}/learner-profile`, (r) =>
    r.fulfill({
      json: {
        level: "INTERMEDIATE",
        familiarity: [],
        goal: null,
        focusPaths: [],
        detectedTechnologies: ["Java", "Spring Boot"],
      },
    }),
  );
  await page.route(`**/api/v1/projects/${ID}/structure`, (r) => r.fulfill({ json: [] }));
  await page.route(`**/api/v1/projects/${ID}/learning-paths`, (r) => r.fulfill({ json: [] }));
});

test("onboarding form is accessible", async ({ page }) => {
  await page.route(`**/api/v1/projects/${ID}/learning-paths/active`, (r) =>
    r.fulfill({ status: 404, json: { status: 404, code: "PATH_NOT_FOUND", detail: "No path." } }),
  );
  await page.goto(`/projects/${ID}/learn`);
  await expect(page.getByRole("form", { name: "Learning profile" })).toBeVisible();
  await expect(
    page.getByRole("radiogroup", { name: "Familiarity with Spring Boot" }),
  ).toBeVisible();
  await expectAccessible(page);
});

test("learning map with details panel is accessible", async ({ page }) => {
  await page.route(`**/api/v1/projects/${ID}/learning-paths/active`, (r) =>
    r.fulfill({
      json: {
        id: "p1",
        status: "ACTIVE",
        goal: null,
        createdAt: "2026-11-29T10:00:00Z",
        activatedAt: "2026-11-29T10:01:00Z",
        archivedAt: null,
        moduleCount: 1,
        topicCount: 2,
        completedTopics: 1,
        model: "qwen3:4b",
        estMinutesRemaining: 10,
        recommendedTopicId: "t2",
        modules: [
          {
            id: "m1",
            pathId: "p1",
            position: 0,
            title: "Persistence",
            summary: "How data is stored.",
            progress: { completed: 1, total: 2 },
            topics: [
              topic("t1", "Entities", { status: "COMPLETED" }),
              topic("t2", "Repositories", {
                position: 1,
                recommended: true,
                prerequisiteIds: ["t1"],
              }),
            ],
          },
        ],
      },
    }),
  );
  await page.route("**/api/v1/topics/*", (r) =>
    r.fulfill({
      json: {
        ...topic("t2", "Repositories", { recommended: true }),
        pathId: "p1",
        description: "Spring Data repositories in the petshop.",
        objectives: ["Explain repositories", "Identify PetRepository"],
        concepts: ["spring.data.repository"],
        prerequisites: [],
        requiredBy: [],
        anchors: [
          {
            fileId: "f",
            path: "petshop/src/repo/PetRepository.java",
            startLine: 3,
            endLine: 9,
            symbol: "com.acme.PetRepository",
            note: null,
            valid: true,
          },
        ],
        lesson: { exists: false, version: null, stale: false },
        practice: { quizzes: 0, bestBand: null },
        readOnly: false,
      },
    }),
  );
  await page.goto(`/projects/${ID}/learn`);
  await expect(page.getByText(/Recommended next:/)).toBeVisible();
  const details = page.getByRole("complementary", { name: "Topic details" });
  await expect(details.getByRole("heading", { name: "Repositories" })).toBeVisible();
  await expectAccessible(page);
});
