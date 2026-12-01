import { expect, test, type Page } from "@playwright/test";
import { expectAccessible, mockBackendUp } from "./fixtures";

/** S7a / S7b in a real browser (mocked API): answering, hint, review, submit, results; axe at all viewports. */

const ID = "0190a000-0000-7000-8000-0000000000ee";
const F = "0190a000-0000-7000-8000-0000000000f1";

const questions = [
  {
    id: "a1",
    position: 0,
    type: "CODE_READING",
    difficulty: "INTERMEDIATE",
    prompt: "What happens to the owner change when pets.save fails?",
    excerpt: {
      path: "src/PetService.java",
      startLine: 23,
      endLine: 28,
      language: "java",
      code: "  @Transactional\n  public Pet addPet(Long ownerId, Pet pet) {\n    Owner owner = owners.find(ownerId);\n    owner.addPet(pet);\n    return pets.save(pet);\n  }",
      modified: null,
    },
    options: ["It is rolled back", "It is committed", "It is retried", "It is logged"],
    hasHint: true,
    answerFormat: "CHOICE",
  },
  {
    id: "a2",
    position: 1,
    type: "EXPLANATION",
    difficulty: "INTERMEDIATE",
    prompt: "Explain why the owner update and the pet save succeed or fail together.",
    excerpt: null,
    options: null,
    hasHint: false,
    answerFormat: "TEXT",
  },
];

const result = (id: string, patch: Record<string, unknown>) => ({
  questionId: id,
  status: "GRADED",
  score: 1,
  correct: true,
  confidence: "HIGH",
  grader: "DETERMINISTIC",
  yourAnswer: { selectedIndex: 0 },
  hintUsed: false,
  expected: { correctIndex: 0 },
  criteria: null,
  feedback: null,
  misconception: null,
  explanation: `addPet runs in one transaction {{cite:${F}:23-28}}.`,
  evidence: [
    {
      marker: `{{cite:${F}:23-28}}`,
      fileId: F,
      path: "src/PetService.java",
      startLine: 23,
      endLine: 28,
    },
  ],
  disputed: false,
  disputeReason: null,
  pendingReason: null,
  ...patch,
});

async function mockQuiz(page: Page) {
  await mockBackendUp(page);
  await page.route("**/api/v1/quizzes/q1", (r) =>
    r.fulfill({
      json: {
        id: "q1",
        topicId: "t2",
        kind: "TOPIC",
        status: "READY",
        questionCount: 2,
        types: ["CODE_READING", "EXPLANATION"],
        createdAt: "2026-11-30T10:00:00Z",
        attempts: 0,
        bestScore: null,
        questions,
        generatorModel: "qwen3:4b",
        verifierModel: "qwen2.5:7b",
      },
    }),
  );
  await page.route("**/api/v1/quizzes/q1/attempts", (r) =>
    r.fulfill({
      status: 201,
      json: {
        id: "at1",
        quizId: "q1",
        status: "IN_PROGRESS",
        startedAt: "2026-11-30T10:05:00Z",
        submittedAt: null,
        answers: questions.map((q) => ({ questionId: q.id, answered: false, hintUsed: false })),
      },
    }),
  );
  await page.route("**/api/v1/attempts/at1/answers/*", (r) =>
    r.fulfill({ json: { questionId: "a1", answered: true } }),
  );
  await page.route("**/api/v1/attempts/at1/questions/a1/hint", (r) =>
    r.fulfill({ json: { hint: "Think about the annotation above the method." } }),
  );
  const graded = {
    id: "at1",
    quizId: "q1",
    status: "GRADED",
    startedAt: "2026-11-30T10:05:00Z",
    submittedAt: "2026-11-30T10:10:00Z",
    answers: questions.map((q) => ({ questionId: q.id, answered: true, hintUsed: q.id === "a1" })),
    score: 1,
    objective: { correct: 1, total: 1 },
    aiEvaluated: 1,
    results: [
      result("a1", { hintUsed: true }),
      result("a2", {
        grader: "qwen2.5:7b",
        confidence: "MEDIUM",
        yourAnswer: { text: "Both changes are in one transaction, so a failure rolls both back." },
        expected: { modelAnswer: "addPet is transactional, so both commit or roll back together." },
        criteria: [
          {
            id: "c1",
            criterion: "Says it is one transaction",
            judgement: "MET",
            reason: "Says so.",
          },
          { id: "c2", criterion: "Mentions rollback", judgement: "MET", reason: "Mentions it." },
        ],
        feedback: {
          didWell: "You named the transaction and the rollback.",
          improve: "Nothing major.",
          keyIdea: "All or nothing.",
        },
      }),
    ],
    gradingJob: null,
    topicCompleted: true,
  };
  await page.route("**/api/v1/attempts/at1/submit", (r) => r.fulfill({ json: graded }));
  await page.route("**/api/v1/attempts/at1/answers/a2/dispute", (r) =>
    r.fulfill({
      json: { ...graded.results[1], disputed: true, disputeReason: "My answer covers it." },
    }),
  );
  await page.route("**/api/v1/attempts/at1", (r) => r.fulfill({ json: graded }));
}

test("a quiz is answered, reviewed and submitted, and the results are accessible", async ({
  page,
}) => {
  await mockQuiz(page);
  await page.goto(`/projects/${ID}/practice/quizzes/q1`);
  await expect(
    page.getByRole("heading", { name: "What happens to the owner change when pets.save fails?" }),
  ).toBeVisible();
  await expect(page.locator("pre")).toContainText("public Pet addPet(Long ownerId, Pet pet)");
  await page.getByRole("radio", { name: "It is rolled back" }).check();
  await page.getByRole("button", { name: "Show hint" }).click();
  await expect(page.getByText("Think about the annotation above the method.")).toBeVisible();
  await expectAccessible(page);

  await page.getByRole("button", { name: /Next/ }).click();
  await page
    .getByRole("textbox")
    .fill("Both changes are in one transaction, so a failure rolls both back.");
  await page.getByRole("button", { name: /Review answers/ }).click();
  await expect(page.getByText("All 2 questions are answered.")).toBeVisible();
  await expectAccessible(page);
  await page.getByRole("button", { name: "Submit answers" }).click();

  await page.waitForURL(`**/projects/${ID}/practice/attempts/at1`);
  await expect(page.getByText("1 of 1 correct")).toBeVisible();
  await expect(page.getByText("AI-evaluated · qwen2.5:7b")).toBeVisible();
  await expect(page.getByText("confidence: medium")).toBeVisible();
  await expect(page.getByText(/Topic completed/)).toBeVisible();
  await expectAccessible(page);

  // Journey 8 ends with a dispute (AC-QZ-06).
  const written = page.getByRole("article", { name: /Explain why the owner update/ });
  await written.getByRole("button", { name: "I disagree" }).click();
  await written.getByLabel(/Why do you disagree/).fill("My answer covers it.");
  const disputed = page.waitForRequest("**/api/v1/attempts/at1/answers/a2/dispute");
  await written.getByRole("button", { name: "Mark as disputed" }).click();
  expect((await disputed).postDataJSON()).toEqual({ reason: "My answer covers it." });
});

const topic = (id: string, title: string, position: number) => ({
  id,
  moduleId: "m1",
  position,
  title,
  difficulty: "INTERMEDIATE",
  estMinutes: 15,
  optional: false,
  generalConcept: false,
  status: "NOT_STARTED",
  prerequisitesMet: true,
  recommended: position === 0,
  prerequisiteIds: [],
});

test("the Practice home with topic quizzes, weak areas and attempts is accessible (P10-04)", async ({
  page,
}) => {
  await mockBackendUp(page);
  await page.route(`**/api/v1/projects/${ID}/learning-paths/active`, (r) =>
    r.fulfill({
      json: {
        id: "p1",
        status: "ACTIVE",
        goal: null,
        createdAt: "2026-11-30T10:00:00Z",
        activatedAt: "2026-11-30T10:01:00Z",
        archivedAt: null,
        moduleCount: 1,
        topicCount: 2,
        completedTopics: 0,
        model: "gemma3:4b",
        estMinutesRemaining: 30,
        recommendedTopicId: "t1",
        modules: [
          {
            id: "m1",
            pathId: "p1",
            position: 0,
            title: "Persistence",
            summary: null,
            progress: { completed: 0, total: 2 },
            topics: [topic("t1", "Transactions", 0), topic("t2", "Repositories", 1)],
          },
        ],
      },
    }),
  );
  await page.route("**/api/v1/topics/t1/quizzes", (r) =>
    r.fulfill({
      json: [
        {
          id: "q1",
          topicId: "t1",
          kind: "TOPIC",
          status: "READY",
          questionCount: 5,
          types: ["CODE_READING", "MCQ", "EXPLANATION"],
          createdAt: "2026-11-30T10:00:00Z",
          attempts: 1,
          bestScore: 0.8,
          job: null,
        },
      ],
    }),
  );
  await page.route("**/api/v1/topics/t2/quizzes", (r) => r.fulfill({ json: [] }));
  await page.route(`**/api/v1/projects/${ID}/attempts?*`, (r) =>
    r.fulfill({
      json: {
        items: [
          {
            id: "at1",
            quizId: "q1",
            topicTitle: "Transactions",
            submittedAt: "2026-11-30T10:10:00Z",
            score: 0.8,
            objective: { correct: 4, total: 5 },
            aiEvaluated: 1,
            pending: 0,
          },
        ],
        page: 0,
        size: 5,
        totalItems: 1,
        totalPages: 1,
      },
    }),
  );
  await page.route(`**/api/v1/projects/${ID}/progress/mastery`, (r) =>
    r.fulfill({
      json: {
        concepts: [
          {
            key: "spring.tx",
            label: "Transactions",
            band: "NEEDS_REVIEW",
            estimate: 0.3,
            evidenceCount: 3,
            aiEvaluatedCount: 1,
            disputedExcluded: 0,
            lastEvidenceAt: "2026-11-30T10:10:00Z",
            topicIds: ["t1"],
          },
        ],
        thresholds: { strong: 0.8, needsReview: 0.5, minEvidence: 2 },
        disclaimer: "Estimated from your quiz answers. AI-evaluated answers can be wrong.",
      },
    }),
  );
  await page.goto(`/projects/${ID}/practice`);
  await expect(page.getByRole("heading", { name: "Practice Lab", level: 1 })).toBeVisible();
  await expect(page.getByRole("button", { name: "Practice weak areas (1 concept)" })).toBeVisible();
  await expect(page.getByText(/4 of 5 correct/)).toBeVisible();
  await expectAccessible(page);
});

test("a quiz can be answered and submitted with the keyboard alone (AC-X-03)", async ({ page }) => {
  await mockQuiz(page);
  await page.goto(`/projects/${ID}/practice/quizzes/q1`);
  const option = page.getByRole("radio", { name: "It is rolled back" });
  await expect(option).toBeVisible();
  await option.focus();
  await page.keyboard.press("Space");
  await expect(option).toBeChecked();
  // Tab forward to "Next" and activate it with Enter.
  for (let i = 0; i < 12; i++) {
    if (
      await page.getByRole("button", { name: /Next/ }).evaluate((b) => b === document.activeElement)
    )
      break;
    await page.keyboard.press("Tab");
  }
  await expect(page.getByRole("button", { name: /Next/ })).toBeFocused();
  await page.keyboard.press("Enter");
  const answer = page.getByRole("textbox");
  await answer.focus();
  await page.keyboard.type("Both changes are in one transaction, so a failure rolls both back.");
  for (let i = 0; i < 12; i++) {
    if (
      await page
        .getByRole("button", { name: /Review answers/ })
        .evaluate((b) => b === document.activeElement)
    )
      break;
    await page.keyboard.press("Tab");
  }
  await page.keyboard.press("Enter");
  await expect(page.getByText("All 2 questions are answered.")).toBeVisible();
  for (let i = 0; i < 12; i++) {
    if (
      await page
        .getByRole("button", { name: "Submit answers" })
        .evaluate((b) => b === document.activeElement)
    )
      break;
    await page.keyboard.press("Tab");
  }
  await page.keyboard.press("Enter");
  await page.waitForURL(`**/projects/${ID}/practice/attempts/at1`);
  await expect(page.getByText("1 of 1 correct")).toBeVisible();
});
