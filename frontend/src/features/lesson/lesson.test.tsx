import { screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { http, HttpResponse } from "msw";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { aiStatusFixture, apiUrl, server } from "@/test/msw";
import { expectNoA11yViolations, renderWithProviders } from "@/test/render";
import { LessonPage, headings, withoutChecks } from "./LessonPage";

/** S6 Lesson (FR-059, FR-060; P7-07, P7-08): reading, generation states, progress with undo. */

const ID = "0190a000-0000-7000-8000-000000000001";
const F = "0190a000-0000-7000-8000-0000000000f1";
const push = vi.hoisted(() => vi.fn());
vi.mock("next/navigation", () => ({
  useRouter: () => ({ push, replace: vi.fn() }),
  usePathname: () => "/",
  useSearchParams: () => new URLSearchParams(),
}));

const topicSummary = (id: string, title: string, status = "NOT_STARTED") => ({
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
const topicView = (patch: Record<string, unknown> = {}) => ({
  ...topicSummary("t2", "Transactions in PetService", "NOT_STARTED"),
  pathId: "p1",
  description: "d",
  objectives: ["Explain transactions", "Identify @Transactional"],
  concepts: ["spring.tx"],
  prerequisites: [
    topicSummary("t1", "Entities", "COMPLETED"),
    topicSummary("t0", "Repositories", "NOT_STARTED"),
  ],
  requiredBy: [],
  anchors: [
    {
      fileId: F,
      path: "src/PetService.java",
      startLine: 22,
      endLine: 28,
      symbol: "com.acme.PetService#addPet",
      note: null,
      valid: true,
    },
  ],
  lesson: { exists: true, version: 1, stale: false },
  practice: { quizzes: 0, bestBand: null },
  readOnly: false,
  ...patch,
});
const MD = `## The concept\nA transaction groups work.\n## Real-world analogy\nLike a bank transfer.\n## How this project implements it\n\n\`\`\`java\n@Transactional\npublic Pet addPet(Long ownerId, Pet pet) {\n\`\`\`\n{{cite:${F}:23-24}}\n\n## Summary\n- All or nothing.\n## Check yourself\nQ: What?\nA: That.`;
const lesson = (patch: Record<string, unknown> = {}) => ({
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
    concept: "A transaction groups work.",
    whyItExists: null,
    implementation: "x",
    walkthrough: null,
    analogy: "Like a bank transfer.",
    commonMistakes: null,
    summary: "- All or nothing.",
    knowledgeChecks: [
      {
        question: "What does @Transactional do here?",
        answer: "It wraps addPet in one transaction [E1].",
      },
    ],
  },
  citations: [{ marker: "m", fileId: F, path: "src/PetService.java", startLine: 23, endLine: 24 }],
  references: [
    { kind: "EXCERPT", fileId: F, path: "src/PetService.java", startLine: 23, endLine: 24 },
    { kind: "ANCHOR", fileId: F, path: "src/PetService.java", startLine: 22, endLine: 28 },
  ],
  ...patch,
});
const path = {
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
        topicSummary("t1", "Entities", "COMPLETED"),
        topicSummary("t2", "Transactions in PetService"),
        topicSummary("t3", "Queries"),
      ],
    },
  ],
};
function sse(events: [string, unknown][]) {
  return new HttpResponse(
    events.map(([e, d]) => `event: ${e}\ndata: ${JSON.stringify(d)}\n\n`).join(""),
    { headers: { "Content-Type": "text/event-stream" } },
  );
}

let viewed = 0;
function serve(opts: { lesson?: unknown; topic?: Record<string, unknown> } = {}) {
  viewed = 0;
  server.use(
    http.get(apiUrl("/api/v1/topics/t2"), () => HttpResponse.json(topicView(opts.topic))),
    http.get(apiUrl("/api/v1/topics/t2/lesson"), () =>
      opts.lesson === null
        ? HttpResponse.json(
            { status: 404, code: "LESSON_NOT_GENERATED", detail: "No lesson yet." },
            { status: 404 },
          )
        : HttpResponse.json(opts.lesson ?? lesson()),
    ),
    http.get(apiUrl(`/api/v1/projects/${ID}/learning-paths/active`), () => HttpResponse.json(path)),
    http.post(apiUrl("/api/v1/topics/t2/lesson/viewed"), () => {
      viewed++;
      return new HttpResponse(null, { status: 204 });
    }),
  );
}

beforeEach(() => push.mockReset());

describe("Lesson page", () => {
  it("shows the lesson with verbatim code, citations, self-checks, sources and navigation; opening it marks it viewed", async () => {
    serve();
    const { container } = renderWithProviders(<LessonPage projectId={ID} topicId="t2" />);
    expect(
      await screen.findByRole("heading", { level: 1, name: "Transactions in PetService" }),
    ).toBeInTheDocument();
    const article = screen.getByRole("article", { name: "Lesson" });
    expect(
      await within(article).findByRole("heading", { name: "The concept" }),
    ).toBeInTheDocument();
    expect(within(article).getByText(/public Pet addPet/)).toBeInTheDocument();
    // The raw "Check yourself" text is replaced by interactive checks.
    expect(within(article).queryByText("Q: What?")).not.toBeInTheDocument();
    const check = within(article).getByText("What does @Transactional do here?");
    await userEvent.click(check);
    expect(within(article).getByText("It wraps addPet in one transaction.")).toBeInTheDocument();
    // Prerequisites: an open one suggests reviewing first.
    expect(
      within(article).getByRole("link", { name: /Repositories.*review first/ }),
    ).toHaveAttribute("href", `/projects/${ID}/learn/topics/t0`);
    // Citation chip → Code workspace.
    await userEvent.click(
      within(article).getByRole("button", {
        name: /, source: src\/PetService\.java lines 23 to 24$/,
      }),
    );
    expect(push).toHaveBeenCalledWith(
      `/projects/${ID}/code?path=src%2FPetService.java&line=23&end=24`,
    );
    const tools = screen.getByRole("complementary", { name: "Lesson tools" });
    expect(within(tools).getByRole("link", { name: "The concept" })).toHaveAttribute(
      "href",
      "#lesson-the-concept",
    );
    expect(within(tools).getByText("Sources (2)")).toBeInTheDocument();
    const footer = screen.getByRole("navigation", { name: "Topic navigation" });
    expect(within(footer).getByRole("link", { name: /Entities/ })).toHaveAttribute(
      "href",
      `/projects/${ID}/learn/topics/t1`,
    );
    expect(within(footer).getByRole("link", { name: /Queries/ })).toHaveAttribute(
      "href",
      `/projects/${ID}/learn/topics/t3`,
    );
    await waitFor(() => expect(viewed).toBe(1));
    await expectNoA11yViolations(container);
  });

  it("Mark complete completes the topic and Undo restores the previous status (P7-08)", async () => {
    serve({ topic: { status: "IN_PROGRESS" } });
    let completed = false;
    let restored: unknown = null;
    server.use(
      http.post(apiUrl("/api/v1/topics/t2/lesson/complete"), () => {
        completed = true;
        return HttpResponse.json({ topicId: "t2", status: "COMPLETED" });
      }),
      http.put(apiUrl("/api/v1/topics/t2/progress"), async ({ request }) => {
        restored = await request.json();
        return HttpResponse.json({
          topicId: "t2",
          status: "IN_PROGRESS",
          source: "MANUAL",
          firstOpenedAt: null,
          completedAt: null,
          updatedAt: "2026-11-30T10:00:00Z",
        });
      }),
    );
    renderWithProviders(<LessonPage projectId={ID} topicId="t2" />);
    await userEvent.click(await screen.findByRole("button", { name: /Mark complete/ }));
    expect(await screen.findByText("Marked complete.")).toBeInTheDocument();
    expect(completed).toBe(true);
    await userEvent.click(screen.getByRole("button", { name: "Undo" }));
    await waitFor(() => expect(restored).toEqual({ status: "IN_PROGRESS" }));
  });

  it("generates the lesson when there is none yet, streaming it in", async () => {
    let gets = 0;
    serve({ lesson: null });
    server.use(
      http.get(apiUrl("/api/v1/topics/t2/lesson"), () => {
        gets++;
        return gets === 1
          ? HttpResponse.json(
              { status: 404, code: "LESSON_NOT_GENERATED", detail: "No lesson yet." },
              { status: 404 },
            )
          : HttpResponse.json(lesson());
      }),
      http.post(apiUrl("/api/v1/topics/t2/lesson"), () =>
        sse([
          [
            "meta",
            {
              generationId: "g",
              model: "gemma3:4b",
              fallbackUsed: false,
              taskType: "LESSON_GENERATION",
              evidence: [
                {
                  id: "E1",
                  fileId: F,
                  path: "src/PetService.java",
                  startLine: 22,
                  endLine: 28,
                  symbol: null,
                  retrievedVia: "anchor",
                },
              ],
              relatedCode: [],
              limitedEvidence: false,
              cached: false,
            },
          ],
          ["delta", { text: "## The concept\nA transaction groups work." }],
          ["done", { id: "l1", markdown: MD, citations: [], outcome: "OK", version: 1 }],
        ]),
      ),
    );
    renderWithProviders(<LessonPage projectId={ID} topicId="t2" />);
    const article = await screen.findByRole("article", { name: "Lesson" });
    expect(
      await within(article).findByText("What does @Transactional do here?"),
    ).toBeInTheDocument();
    expect(gets).toBeGreaterThanOrEqual(2);
  });

  it("a failed regeneration keeps the current lesson visible (FR-060)", async () => {
    serve();
    server.use(
      http.post(apiUrl("/api/v1/topics/t2/lesson"), () =>
        sse([
          [
            "error",
            {
              status: 502,
              code: "INVALID_OUTPUT",
              detail: "The lesson didn't meet the quality checks.",
              hint: "Try again.",
            },
          ],
        ]),
      ),
    );
    renderWithProviders(<LessonPage projectId={ID} topicId="t2" />);
    const tools = await screen.findByRole("complementary", { name: "Lesson tools" });
    await userEvent.click(await within(tools).findByRole("button", { name: /Regenerate lesson/ }));
    const alert = await screen.findByRole("alert");
    expect(alert).toHaveTextContent("didn't meet the quality checks");
    expect(alert).toHaveTextContent("Your previous lesson is kept.");
    expect(screen.getByRole("heading", { name: "The concept" })).toBeInTheDocument();
  });

  it("with AI unavailable and no lesson, the topic's own code is still shown", async () => {
    serve({ lesson: null, topic: { lesson: { exists: false, version: null, stale: false } } });
    server.use(
      http.get(apiUrl("/api/v1/ai/status"), () =>
        HttpResponse.json({ ...aiStatusFixture, state: "UNAVAILABLE", ollamaReachable: false }),
      ),
    );
    renderWithProviders(<LessonPage projectId={ID} topicId="t2" />);
    const note = await screen.findByRole("note");
    expect(note).toHaveTextContent("can't be generated right now");
    expect(within(note).getByRole("link", { name: "PetService.java:22–28" })).toBeInTheDocument();
  });
});

describe("lesson helpers", () => {
  it("finds headings and removes the self-check section", () => {
    expect(headings("## The concept\nx\n## Summary\n- y").map((h) => h.id)).toEqual([
      "lesson-the-concept",
      "lesson-summary",
    ]);
    expect(withoutChecks("## Summary\n- y\n## Check yourself\nQ: a\nA: b")).toBe("## Summary\n- y");
    expect(withoutChecks("## Check yourself\nQ: a\nA: b\n## Summary\n- y")).toBe("## Summary\n- y");
  });
});
