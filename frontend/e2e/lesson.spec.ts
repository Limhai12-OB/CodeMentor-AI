import { expect, test } from "@playwright/test";
import { expectAccessible, mockBackendUp } from "./fixtures";

/** S6 Lesson in a real browser (mocked API): reading layout, excerpts, checks, footer; axe at all viewports. */

const ID = "0190a000-0000-7000-8000-0000000000ee";
const F = "0190a000-0000-7000-8000-0000000000f1";
const summary = (id: string, title: string, status = "NOT_STARTED") => ({
  id,
  moduleId: "m1",
  position: 0,
  title,
  difficulty: "INTERMEDIATE",
  estMinutes: 15,
  optional: false,
  generalConcept: false,
  status,
  prerequisitesMet: true,
  recommended: false,
  prerequisiteIds: [],
});
const MD = `## The concept\nA transaction groups database work so it all succeeds or nothing does.\n## Real-world analogy\nLike a bank transfer.\n## How this project implements it\n\n\`\`\`java\n@Transactional\npublic Pet addPet(Long ownerId, Pet pet) {\n\`\`\`\n{{cite:${F}:23-24}}\n\n## Step-by-step walkthrough\n1. The owner is loaded {{cite:${F}:25-25}}.\n## Summary\n- All or nothing.\n## Check yourself\nQ: What?\nA: That.`;

test("a lesson reads well and is accessible", async ({ page }) => {
  await mockBackendUp(page);
  await page.route("**/api/v1/topics/t2", (r) =>
    r.fulfill({
      json: {
        ...summary("t2", "Transactions in PetService", "IN_PROGRESS"),
        pathId: "p1",
        description: "d",
        objectives: ["Explain transactions", "Identify @Transactional"],
        concepts: ["spring.tx"],
        prerequisites: [summary("t1", "Entities", "COMPLETED")],
        requiredBy: [],
        anchors: [
          {
            fileId: F,
            path: "src/PetService.java",
            startLine: 22,
            endLine: 28,
            symbol: null,
            note: null,
            valid: true,
          },
        ],
        lesson: { exists: true, version: 1, stale: false },
        practice: { quizzes: 0, bestBand: null },
        readOnly: false,
      },
    }),
  );
  await page.route("**/api/v1/topics/t2/lesson", (r) =>
    r.fulfill({
      json: {
        id: "l1",
        topicId: "t2",
        version: 1,
        depth: "INTERMEDIATE",
        markdown: MD,
        model: "gemma3:4b",
        wordCount: 400,
        stale: false,
        createdAt: "2026-11-30T10:00:00Z",
        sections: {
          concept: "x",
          whyItExists: null,
          implementation: "x",
          walkthrough: "x",
          analogy: "x",
          commonMistakes: null,
          summary: "x",
          knowledgeChecks: [
            {
              question: "What does @Transactional do here?",
              answer: "It wraps addPet in one transaction.",
            },
          ],
        },
        citations: [],
        references: [
          { kind: "EXCERPT", fileId: F, path: "src/PetService.java", startLine: 23, endLine: 24 },
        ],
      },
    }),
  );
  await page.route("**/api/v1/topics/t2/lesson/viewed", (r) => r.fulfill({ status: 204 }));
  await page.route(`**/api/v1/projects/${ID}/learning-paths/active`, (r) =>
    r.fulfill({
      json: {
        id: "p1",
        status: "ACTIVE",
        goal: null,
        createdAt: "2026-11-29T10:00:00Z",
        activatedAt: null,
        archivedAt: null,
        moduleCount: 1,
        topicCount: 3,
        completedTopics: 1,
        model: "gemma3:4b",
        estMinutesRemaining: 30,
        recommendedTopicId: "t2",
        modules: [
          {
            id: "m1",
            pathId: "p1",
            position: 0,
            title: "Persistence",
            summary: null,
            progress: { completed: 1, total: 3 },
            topics: [
              summary("t1", "Entities", "COMPLETED"),
              summary("t2", "Transactions in PetService", "IN_PROGRESS"),
              summary("t3", "Queries"),
            ],
          },
        ],
      },
    }),
  );
  await page.goto(`/projects/${ID}/learn/topics/t2`);
  const article = page.getByRole("article", { name: "Lesson" });
  await expect(
    article.getByRole("heading", { name: "How this project implements it" }),
  ).toBeVisible();
  await expect(article.locator("pre")).toContainText("public Pet addPet(Long ownerId, Pet pet)");
  await article.getByText("What does @Transactional do here?").click();
  await expect(article.getByText("It wraps addPet in one transaction.")).toBeVisible();
  await expect(
    page
      .getByRole("navigation", { name: "Topic navigation" })
      .getByRole("link", { name: /Queries/ }),
  ).toBeVisible();
  await expectAccessible(page);
});
