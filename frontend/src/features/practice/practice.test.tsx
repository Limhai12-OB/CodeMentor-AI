import { screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { http, HttpResponse } from "msw";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { apiUrl, problem, server } from "@/test/msw";
import { expectNoA11yViolations, renderWithProviders } from "@/test/render";
import { AttemptResults } from "./AttemptResults";
import { PracticePage } from "./PracticePage";
import { answered, QuizRunner } from "./QuizRunner";

/** S7 / S7a / S7b Practice (FR-091–FR-102; P8-12, P8-13, P8-14): real API shapes via MSW. */

const P = "0190a000-0000-7000-8000-000000000001";
const F = "0190a000-0000-7000-8000-0000000000f1";
const push = vi.hoisted(() => vi.fn());
vi.mock("next/navigation", () => ({
  useRouter: () => ({ push, replace: vi.fn() }),
  usePathname: () => `/projects/${P}/practice`,
  useSearchParams: () => new URLSearchParams(),
}));

const topic = (id: string, title: string, patch: Record<string, unknown> = {}) => ({
  id,
  moduleId: "m1",
  position: 0,
  title,
  difficulty: "INTERMEDIATE",
  estMinutes: 15,
  optional: false,
  generalConcept: false,
  status: "NOT_STARTED",
  prerequisitesMet: true,
  recommended: false,
  prerequisiteIds: [],
  ...patch,
});
const path = {
  id: "p1",
  status: "ACTIVE",
  goal: null,
  createdAt: "2026-11-30T10:00:00Z",
  activatedAt: "2026-11-30T10:01:00Z",
  archivedAt: null,
  moduleCount: 1,
  topicCount: 2,
  completedTopics: 0,
  model: "qwen3:4b",
  estMinutesRemaining: 30,
  recommendedTopicId: "t1",
  modules: [
    {
      id: "m1",
      pathId: "p1",
      position: 1,
      title: "Persistence",
      summary: null,
      progress: { completed: 0, total: 2 },
      topics: [topic("t1", "Transactions"), topic("t2", "Repositories", { position: 1 })],
    },
  ],
};
const quizSummary = (patch: Record<string, unknown> = {}) => ({
  id: "q1",
  topicId: "t1",
  kind: "TOPIC",
  status: "READY",
  questionCount: 3,
  types: ["CODE_READING", "TRUE_FALSE", "EXPLANATION"],
  createdAt: "2026-11-30T10:00:00Z",
  attempts: 0,
  bestScore: null,
  job: null,
  ...patch,
});
const questions = [
  {
    id: "a1",
    position: 0,
    type: "CODE_READING",
    difficulty: "INTERMEDIATE",
    prompt: "What happens when pets.save fails?",
    excerpt: {
      path: "src/PetService.java",
      startLine: 23,
      endLine: 25,
      language: "java",
      code: "  @Transactional\n  public Pet addPet(Long ownerId, Pet pet) {\n    owner.addPet(pet);",
      modified: null,
    },
    options: ["It rolls back", "It commits", "It retries", "It logs"],
    hasHint: true,
    answerFormat: "CHOICE",
  },
  {
    id: "a2",
    position: 1,
    type: "DEBUGGING",
    difficulty: "INTERMEDIATE",
    prompt: "After the change, what happens on failure?",
    excerpt: {
      path: "src/PetService.java",
      startLine: 23,
      endLine: 24,
      language: "java",
      code: "\n  public Pet addPet(Long ownerId, Pet pet) {",
      modified: { line: 23, before: "@Transactional", after: "", operator: "REMOVE_ANNOTATION" },
    },
    options: ["Owner change stays", "Both roll back", "Won't compile", "Retries"],
    hasHint: false,
    answerFormat: "CHOICE",
  },
  {
    id: "a3",
    position: 2,
    type: "EXPLANATION",
    difficulty: "INTERMEDIATE",
    prompt: "Explain why both changes succeed or fail together.",
    excerpt: null,
    options: null,
    hasHint: false,
    answerFormat: "TEXT",
  },
];
const quizView = {
  ...quizSummary(),
  questions,
  generatorModel: "qwen3:4b",
  verifierModel: "qwen2.5:7b",
};
const attemptView = (patch: Record<string, unknown> = {}) => ({
  id: "at1",
  quizId: "q1",
  status: "IN_PROGRESS",
  startedAt: "2026-11-30T10:05:00Z",
  submittedAt: null,
  answers: questions.map((q) => ({ questionId: q.id, answered: false, hintUsed: false })),
  ...patch,
});
const result = (id: string, patch: Record<string, unknown> = {}) => ({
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
const attemptResult = (patch: Record<string, unknown> = {}) => ({
  ...attemptView({ status: "GRADED", submittedAt: "2026-11-30T10:10:00Z" }),
  score: 0.833,
  objective: { correct: 1, total: 2 },
  aiEvaluated: 1,
  results: [
    result("a1", { hintUsed: true }),
    result("a2", { score: 0, correct: false, yourAnswer: { selectedIndex: 1 } }),
    result("a3", {
      score: 0.5,
      correct: false,
      confidence: "MEDIUM",
      grader: "qwen2.5:7b",
      yourAnswer: { text: "It is one transaction." },
      expected: { modelAnswer: "addPet is transactional, so both commit or roll back together." },
      criteria: [
        { id: "c1", criterion: "Says it is one transaction", judgement: "MET", reason: "Says so." },
        { id: "c2", criterion: "Mentions rollback", judgement: "NOT_MET", reason: "Missing." },
      ],
      feedback: {
        didWell: "You named the transaction.",
        improve: "Say what happens on failure.",
        keyIdea: "All or nothing.",
      },
      misconception: "Thinks commit happens per statement.",
    }),
  ],
  gradingJob: null,
  topicCompleted: true,
  ...patch,
});

beforeEach(() => push.mockReset());

describe("S7 Practice home", () => {
  it("lists topic quizzes with their types and recent attempts", async () => {
    server.use(
      http.get(apiUrl(`/api/v1/projects/${P}/learning-paths/active`), () =>
        HttpResponse.json(path),
      ),
      http.get(apiUrl("/api/v1/topics/t1/quizzes"), () =>
        HttpResponse.json([quizSummary({ attempts: 2, bestScore: 0.8 })]),
      ),
      http.get(apiUrl("/api/v1/topics/t2/quizzes"), () => HttpResponse.json([])),
      http.get(apiUrl(`/api/v1/projects/${P}/attempts`), () =>
        HttpResponse.json({
          items: [
            {
              id: "at1",
              quizId: "q1",
              topicTitle: "Spring DI",
              submittedAt: "2026-11-30T10:10:00Z",
              score: 0.8,
              objective: { correct: 4, total: 5 },
              aiEvaluated: 1,
              pending: 1,
            },
          ],
          page: 0,
          size: 5,
          totalItems: 1,
          totalPages: 1,
        }),
      ),
    );
    const { container } = renderWithProviders(<PracticePage projectId={P} />);
    const row = (await screen.findByText("Transactions", { selector: "span.font-medium" })).closest(
      "li",
    )!;
    await waitFor(() =>
      expect(within(row).getByText("Best: 80% · 2 attempts")).toBeInTheDocument(),
    );
    expect(within(row).getByText("Code reading")).toBeInTheDocument();
    expect(within(row).getByRole("link", { name: "Retake" })).toHaveAttribute(
      "href",
      `/projects/${P}/practice/quizzes/q1`,
    );
    expect(within(row).getByRole("button", { name: "New questions" })).toBeInTheDocument();
    const other = screen.getByText("Repositories").closest("li")!;
    await waitFor(() => expect(within(other).getByText("Not attempted")).toBeInTheDocument());
    expect(within(other).getByRole("button", { name: "Start quiz" })).toBeInTheDocument();
    expect(screen.getByText(/4 of 5 correct · .* · 1 pending evaluation/)).toBeInTheDocument();
    // Coding exercises are out of scope (FR-101): nothing suggests them.
    expect(screen.queryByText(/coding exercise/i)).not.toBeInTheDocument();
    await expectNoA11yViolations(container);
  });

  it("explains how to start without a path (E20) and without attempts (E21)", async () => {
    server.use(
      http.get(apiUrl(`/api/v1/projects/${P}/learning-paths/active`), () =>
        problem(404, "PATH_NOT_FOUND", "No active path."),
      ),
      http.get(apiUrl(`/api/v1/projects/${P}/attempts`), () =>
        HttpResponse.json({ items: [], page: 0, size: 5, totalItems: 0, totalPages: 0 }),
      ),
    );
    renderWithProviders(<PracticePage projectId={P} />);
    expect(await screen.findByText("No learning path yet")).toBeInTheDocument();
    expect(screen.getByRole("link", { name: "Start onboarding" })).toHaveAttribute(
      "href",
      `/projects/${P}/learn`,
    );
  });

  it("generates a quiz, follows the job and opens the runner", async () => {
    let created = false;
    server.use(
      http.get(apiUrl(`/api/v1/projects/${P}/learning-paths/active`), () =>
        HttpResponse.json(path),
      ),
      http.get(apiUrl("/api/v1/topics/:id/quizzes"), () => HttpResponse.json([])),
      http.get(apiUrl(`/api/v1/projects/${P}/attempts`), () =>
        HttpResponse.json({ items: [], page: 0, size: 5, totalItems: 0, totalPages: 0 }),
      ),
      http.post(apiUrl("/api/v1/topics/t1/quizzes"), async ({ request }) => {
        expect(await request.json()).toEqual({ questionCount: 5 });
        created = true;
        return HttpResponse.json(
          { job: { id: "j1", type: "GENERATE_QUIZ", status: "QUEUED" }, quizId: "q9" },
          { status: 202 },
        );
      }),
      http.get(apiUrl("/api/v1/jobs/j1"), () =>
        HttpResponse.json({
          id: "j1",
          type: "GENERATE_QUIZ",
          status: "SUCCEEDED",
          projectId: P,
          stage: "SAVING",
          progress: 1,
          message: "5 questions ready",
          counters: {},
          error: null,
          etaMs: null,
          elapsedMs: 9000,
          resumable: false,
          resultRef: { type: "QUIZ", id: "q9" },
          createdAt: "2026-11-30T10:00:00Z",
          updatedAt: "2026-11-30T10:00:09Z",
        }),
      ),
      http.get(apiUrl("/api/v1/jobs/j1/events"), () => new HttpResponse(null, { status: 404 })),
    );
    renderWithProviders(<PracticePage projectId={P} />);
    const row = (await screen.findByText("Transactions", { selector: "span.font-medium" })).closest(
      "li",
    )!;
    const start = await within(row).findByRole("button", { name: "Start quiz" });
    await waitFor(() => expect(start).toBeEnabled());
    await userEvent.click(start);
    await waitFor(() => expect(push).toHaveBeenCalledWith(`/projects/${P}/practice/quizzes/q9`));
    expect(created).toBe(true);
  });

  it("offers a weak-areas quiz when concepts need review, and opens it (FR-099)", async () => {
    let created: unknown = null;
    server.use(
      http.get(apiUrl(`/api/v1/projects/${P}/learning-paths/active`), () =>
        HttpResponse.json(path),
      ),
      http.get(apiUrl("/api/v1/topics/:id/quizzes"), () => HttpResponse.json([])),
      http.get(apiUrl(`/api/v1/projects/${P}/attempts`), () =>
        HttpResponse.json({ items: [], page: 0, size: 5, totalItems: 0, totalPages: 0 }),
      ),
      http.get(apiUrl(`/api/v1/projects/${P}/progress/mastery`), () =>
        HttpResponse.json({
          concepts: [
            {
              key: "spring.tx",
              label: "Transactions",
              band: "NEEDS_REVIEW",
              estimate: 0.3,
              evidenceCount: 3,
              aiEvaluatedCount: 0,
              disputedExcluded: 0,
              lastEvidenceAt: null,
              topicIds: [],
            },
            {
              key: "spring.di",
              label: "Dependency injection",
              band: "STRONG",
              estimate: 0.9,
              evidenceCount: 4,
              aiEvaluatedCount: 0,
              disputedExcluded: 0,
              lastEvidenceAt: null,
              topicIds: [],
            },
          ],
          thresholds: { strong: 0.8, needsReview: 0.5, minEvidence: 2 },
          disclaimer: "d",
        }),
      ),
      http.post(apiUrl(`/api/v1/projects/${P}/quizzes/weak-areas`), async ({ request }) => {
        created = await request.json();
        return HttpResponse.json(
          { job: { id: "j7", type: "GENERATE_QUIZ", status: "QUEUED" }, quizId: "q7" },
          { status: 202 },
        );
      }),
      http.get(apiUrl("/api/v1/jobs/j7"), () =>
        HttpResponse.json({
          id: "j7",
          type: "GENERATE_QUIZ",
          status: "SUCCEEDED",
          projectId: P,
          stage: "SAVING",
          progress: 1,
          message: "5 questions ready",
          counters: {},
          error: null,
          etaMs: null,
          elapsedMs: 9000,
          resumable: false,
          resultRef: { type: "QUIZ", id: "q7" },
          createdAt: "2026-11-30T10:00:00Z",
          updatedAt: "2026-11-30T10:00:09Z",
        }),
      ),
      http.get(apiUrl("/api/v1/jobs/j7/events"), () => new HttpResponse(null, { status: 404 })),
    );
    renderWithProviders(<PracticePage projectId={P} />);
    const section = await screen.findByRole("region", { name: "Weak areas" });
    // Only weak concepts are listed; strong ones aren't.
    expect(within(section).getByText("Transactions")).toBeInTheDocument();
    expect(within(section).queryByText("Dependency injection")).not.toBeInTheDocument();
    const start = within(section).getByRole("button", { name: "Practice weak areas (1 concept)" });
    await waitFor(() => expect(start).toBeEnabled());
    await userEvent.click(start);
    await waitFor(() => expect(push).toHaveBeenCalledWith(`/projects/${P}/practice/quizzes/q7`));
    expect(created).toEqual({ questionCount: 5 });
  });

  it("shows why generation failed (E13) and offers Try again", async () => {
    server.use(
      http.get(apiUrl(`/api/v1/projects/${P}/learning-paths/active`), () =>
        HttpResponse.json(path),
      ),
      http.get(apiUrl("/api/v1/topics/:id/quizzes"), () => HttpResponse.json([])),
      http.get(apiUrl(`/api/v1/projects/${P}/attempts`), () =>
        HttpResponse.json({ items: [], page: 0, size: 5, totalItems: 0, totalPages: 0 }),
      ),
      http.post(apiUrl("/api/v1/topics/t1/quizzes"), () =>
        HttpResponse.json(
          { job: { id: "j2", type: "GENERATE_QUIZ", status: "QUEUED" }, quizId: "q8" },
          { status: 202 },
        ),
      ),
      http.get(apiUrl("/api/v1/jobs/j2"), () =>
        HttpResponse.json({
          id: "j2",
          type: "GENERATE_QUIZ",
          status: "FAILED",
          projectId: P,
          stage: "VERIFYING",
          progress: null,
          message: null,
          counters: {},
          error: {
            code: "INVALID_OUTPUT",
            detail: "Only 2 question(s) passed the quality checks, even after one retry.",
            hint: "Try again, or choose another model for quizzes in AI settings.",
          },
          etaMs: null,
          elapsedMs: 20000,
          resumable: false,
          resultRef: null,
          createdAt: "2026-11-30T10:00:00Z",
          updatedAt: "2026-11-30T10:00:20Z",
        }),
      ),
      http.get(apiUrl("/api/v1/jobs/j2/events"), () => new HttpResponse(null, { status: 404 })),
    );
    renderWithProviders(<PracticePage projectId={P} />);
    const row = (await screen.findByText("Transactions", { selector: "span.font-medium" })).closest(
      "li",
    )!;
    const start = await within(row).findByRole("button", { name: "Start quiz" });
    await waitFor(() => expect(start).toBeEnabled());
    await userEvent.click(start);
    const alert = await within(row).findByRole("alert");
    expect(alert).toHaveTextContent("Couldn't create a reliable quiz");
    expect(alert).toHaveTextContent("Only 2 question(s) passed");
    expect(within(alert).getByRole("link", { name: "Open AI settings" })).toHaveAttribute(
      "href",
      "/settings/ai",
    );
    expect(within(row).getByRole("button", { name: "Try again" })).toBeInTheDocument();
  });
});

describe("S7a Quiz runner", () => {
  it("answers, saves, shows a hint, reviews unanswered questions and submits", async () => {
    sessionStorage.clear();
    const saved: { id: string; body: unknown }[] = [];
    let submitted: unknown = null;
    server.use(
      http.get(apiUrl("/api/v1/quizzes/q1"), () => HttpResponse.json(quizView)),
      http.post(apiUrl("/api/v1/quizzes/q1/attempts"), () =>
        HttpResponse.json(attemptView(), { status: 201 }),
      ),
      http.put(apiUrl("/api/v1/attempts/at1/answers/:qid"), async ({ request, params }) => {
        saved.push({ id: String(params.qid), body: await request.json() });
        return HttpResponse.json({ questionId: params.qid, answered: true });
      }),
      http.post(apiUrl("/api/v1/attempts/at1/questions/a1/hint"), () =>
        HttpResponse.json({ hint: "Think about the annotation." }),
      ),
      http.post(apiUrl("/api/v1/attempts/at1/submit"), async ({ request }) => {
        submitted = await request.json();
        return HttpResponse.json(attemptResult({ status: "GRADING" }), { status: 202 });
      }),
    );
    const { container } = renderWithProviders(<QuizRunner projectId={P} quizId="q1" />);
    expect(
      await screen.findByRole("heading", { name: "What happens when pets.save fails?" }),
    ).toBeInTheDocument();
    expect(screen.getByText("src/PetService.java 23–25")).toBeInTheDocument();
    await userEvent.click(screen.getByRole("radio", { name: "It rolls back" }));
    await waitFor(() => expect(saved).toEqual([{ id: "a1", body: { selectedIndex: 0 } }]));
    await userEvent.click(screen.getByRole("button", { name: "Show hint" }));
    expect(await screen.findByText("Think about the annotation.")).toBeInTheDocument();
    expect(screen.getByText("Hint shown")).toBeInTheDocument();
    await expectNoA11yViolations(container);

    await userEvent.click(screen.getByRole("button", { name: /Next/ }));
    // The debugging question labels the modified line and the original.
    expect(screen.getByText(/modified version/)).toBeInTheDocument();
    expect(screen.getByText("(line removed)")).toBeInTheDocument();
    expect(screen.getByText(/This change exists only in this question/)).toBeInTheDocument();
    await userEvent.click(screen.getByRole("button", { name: /Next/ }));
    await userEvent.type(screen.getByRole("textbox"), "Both are one transaction.");
    expect(screen.getByText("25 / 2000")).toBeInTheDocument();
    await userEvent.click(screen.getByRole("button", { name: /Review answers/ }));
    expect(screen.getByText(/1 of 3 question is not answered/)).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Question 2" })).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Question 2, not answered" })).toBeInTheDocument();

    await userEvent.click(screen.getByRole("button", { name: "Submit answers" }));
    await waitFor(() => expect(push).toHaveBeenCalledWith(`/projects/${P}/practice/attempts/at1`));
    expect(submitted).toEqual({
      answers: [
        { questionId: "a1", selectedIndex: 0, booleanAnswer: null, text: null },
        {
          questionId: "a3",
          selectedIndex: null,
          booleanAnswer: null,
          text: "Both are one transaction.",
        },
      ],
    });
  });

  it("explains a quiz that isn't ready", async () => {
    server.use(
      http.get(apiUrl("/api/v1/quizzes/q2"), () =>
        problem(409, "QUIZ_NOT_READY", "This quiz is still being generated."),
      ),
    );
    renderWithProviders(<QuizRunner projectId={P} quizId="q2" />);
    expect(await screen.findByText("This quiz isn't ready")).toBeInTheDocument();
    expect(screen.getByRole("link", { name: "Back to Practice Lab" })).toBeInTheDocument();
  });

  it("counts an answer as given only when it has content", () => {
    expect(answered(undefined)).toBe(false);
    expect(answered({ text: "  " })).toBe(false);
    expect(answered({ text: "x" })).toBe(true);
    expect(answered({ selectedIndex: 0 })).toBe(true);
    expect(answered({ booleanAnswer: false })).toBe(true);
  });
});

describe("S7b Attempt results", () => {
  it("shows scores, expected answers, AI feedback with confidence, sources and disputes", async () => {
    let disputed: unknown = null;
    server.use(
      http.get(apiUrl("/api/v1/attempts/at1"), () => HttpResponse.json(attemptResult())),
      http.get(apiUrl("/api/v1/quizzes/q1"), () => HttpResponse.json(quizView)),
      http.post(apiUrl("/api/v1/attempts/at1/answers/a3/dispute"), async ({ request }) => {
        disputed = await request.json();
        return HttpResponse.json(result("a3", { disputed: true }));
      }),
    );
    const { container } = renderWithProviders(<AttemptResults projectId={P} attemptId="at1" />);
    expect(await screen.findByText("1 of 2 correct")).toBeInTheDocument();
    expect(screen.getByText("1 answer evaluated by qwen2.5:7b")).toBeInTheDocument();
    expect(screen.getByText(/Topic completed/)).toBeInTheDocument();
    const first = await screen.findByRole("article", { name: /What happens when pets.save fails/ });
    expect(within(first).getByText("Hint used")).toBeInTheDocument();
    expect(within(first).getAllByText("It rolls back").length).toBeGreaterThan(0);
    expect(
      within(first).getAllByRole("link", { name: /source: src\/PetService.java lines 23 to 28/ })
        .length,
    ).toBeGreaterThan(0);
    const written = await waitFor(() =>
      screen.getByRole("article", { name: /Explain why both changes/ }),
    );
    expect(within(written).getByText("AI-evaluated · qwen2.5:7b")).toBeInTheDocument();
    expect(within(written).getByText("confidence: medium")).toBeInTheDocument();
    expect(within(written).getByText("Mentions rollback")).toBeInTheDocument();
    expect(within(written).getByText("Thinks commit happens per statement.")).toBeInTheDocument();
    expect(
      within(written).getByText(/addPet is transactional, so both commit/),
    ).toBeInTheDocument();
    await expectNoA11yViolations(container);

    await userEvent.click(within(written).getByRole("button", { name: "I disagree" }));
    await userEvent.type(within(written).getByLabelText(/Why do you disagree/), "It was right.");
    await userEvent.click(within(written).getByRole("button", { name: "Mark as disputed" }));
    await waitFor(() => expect(disputed).toEqual({ reason: "It was right." }));
  });

  it("lists pending evaluations (E24) and evaluates them on request", async () => {
    let evaluated = false;
    server.use(
      http.get(apiUrl("/api/v1/attempts/at1"), () =>
        HttpResponse.json(
          attemptResult({
            status: "PARTIALLY_PENDING",
            score: null,
            aiEvaluated: 0,
            topicCompleted: false,
            results: [
              result("a1"),
              result("a2"),
              result("a3", {
                status: "PENDING",
                score: null,
                correct: null,
                confidence: null,
                grader: null,
                yourAnswer: { text: "One transaction." },
                expected: { modelAnswer: "m" },
                pendingReason: "AI_UNAVAILABLE",
              }),
            ],
          }),
        ),
      ),
      http.get(apiUrl("/api/v1/quizzes/q1"), () => HttpResponse.json(quizView)),
      http.post(apiUrl("/api/v1/attempts/at1/evaluate"), async ({ request }) => {
        expect(await request.json()).toEqual({ scope: "PENDING" });
        evaluated = true;
        return HttpResponse.json(
          { job: { id: "j3", type: "GRADE_ATTEMPT", status: "QUEUED" } },
          { status: 202 },
        );
      }),
      http.get(apiUrl("/api/v1/jobs/j3"), () =>
        HttpResponse.json({
          id: "j3",
          type: "GRADE_ATTEMPT",
          status: "RUNNING",
          projectId: P,
          stage: "GRADING",
          progress: 0,
          message: null,
          counters: {},
          error: null,
          etaMs: null,
          elapsedMs: 100,
          resumable: false,
          resultRef: null,
          createdAt: "2026-11-30T10:00:00Z",
          updatedAt: "2026-11-30T10:00:00Z",
        }),
      ),
      http.get(apiUrl("/api/v1/jobs/j3/events"), () => new HttpResponse(null, { status: 404 })),
    );
    renderWithProviders(<AttemptResults projectId={P} attemptId="at1" />);
    expect(await screen.findByText(/Waiting for AI evaluation \(1 answer\)/)).toBeInTheDocument();
    const button = screen.getByRole("button", { name: "Evaluate now" });
    await waitFor(() => expect(button).toBeEnabled());
    await userEvent.click(button);
    await waitFor(() => expect(evaluated).toBe(true));
    expect(await screen.findByText("Evaluating your written answers…")).toBeInTheDocument();
  });
});
