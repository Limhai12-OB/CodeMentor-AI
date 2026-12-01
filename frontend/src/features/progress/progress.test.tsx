import { screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { http, HttpResponse } from "msw";
import { describe, expect, it, vi } from "vitest";
import { apiUrl, server } from "@/test/msw";
import { expectNoA11yViolations, renderWithProviders } from "@/test/render";
import { ProgressPage } from "./ProgressPage";

/** S8 Learning Progress (P9-07): bands with evidence, history, reset, and states E20–E22. */

const P = "0190a000-0000-7000-8000-0000000000aa";

vi.mock("next/navigation", () => ({
  useRouter: () => ({ push: vi.fn(), replace: vi.fn() }),
  usePathname: () => "/projects/0190a000-0000-7000-8000-0000000000aa/progress",
  useSearchParams: () => new URLSearchParams(),
}));
const T1 = "0190a000-0000-7000-8000-0000000000b1";
const T2 = "0190a000-0000-7000-8000-0000000000b2";

const summary = {
  pathId: "path-1",
  overall: { completed: 9, total: 24, percent: 38 },
  modules: [
    { moduleId: "m1", title: "Foundations", completed: 5, total: 5 },
    { moduleId: "m2", title: "Persistence", completed: 3, total: 7 },
  ],
  quizzesTaken: 4,
  lastActivityAt: "2026-12-01T10:00:00Z",
  timeThisWeekSeconds: 1800,
};

const concept = (
  key: string,
  label: string,
  band: string,
  patch: Record<string, unknown> = {},
) => ({
  key,
  label,
  band,
  estimate: band === "NOT_ENOUGH_DATA" ? null : 0.9,
  evidenceCount: band === "NOT_ENOUGH_DATA" ? 0 : 3,
  aiEvaluatedCount: 0,
  disputedExcluded: 0,
  lastEvidenceAt: band === "NOT_ENOUGH_DATA" ? null : "2026-12-01T10:00:00Z",
  topicIds: [T1],
  ...patch,
});

const mastery = {
  concepts: [
    concept("spring.di", "Dependency injection", "STRONG", {
      evidenceCount: 6,
      aiEvaluatedCount: 2,
    }),
    concept("spring.tx", "Transactions", "NEEDS_REVIEW", {
      estimate: 0.3,
      disputedExcluded: 1,
      topicIds: [T2],
    }),
    concept("spring.security", "Security filters", "NOT_ENOUGH_DATA"),
  ],
  thresholds: { strong: 0.8, needsReview: 0.5, minEvidence: 2 },
  disclaimer: "Estimated from your quiz answers. AI-evaluated answers can be wrong.",
};

const history = (id: string, title: string, createdAt: string, topicId: string | null = null) => ({
  id,
  type: "LESSON_OPENED",
  title,
  ref: { type: "LESSON", id: "l1" },
  topicId,
  sessionId: null,
  payload: {},
  createdAt,
});

function mockProgress(overrides: Partial<Record<string, unknown>> = {}) {
  const requests: string[] = [];
  server.use(
    http.get(apiUrl(`/api/v1/projects/${P}`), () =>
      HttpResponse.json({ id: P, name: "spring-petshop" }),
    ),
    http.get(apiUrl(`/api/v1/projects/${P}/progress`), () =>
      HttpResponse.json(overrides.summary ?? summary),
    ),
    http.get(apiUrl(`/api/v1/projects/${P}/progress/mastery`), () =>
      HttpResponse.json(overrides.mastery ?? mastery),
    ),
    http.get(apiUrl(`/api/v1/projects/${P}/recommendations`), () =>
      HttpResponse.json(
        overrides.recommendations ?? [
          {
            kind: "REVIEW_WEAK_CONCEPT",
            topicId: T2,
            title: "Transactions",
            reasons: [{ code: "WEAK_CONCEPT", facts: { answers: 3 } }],
            reasonText: "Review “Transactions”: your last 3 answers on it were mostly incorrect.",
            coachNote: "Go back over Transactions before starting a new topic.",
          },
        ],
      ),
    ),
    http.get(apiUrl(`/api/v1/projects/${P}/attempts`), () =>
      HttpResponse.json(
        overrides.attempts ?? {
          items: [
            {
              id: "at1",
              quizId: "q1",
              topicTitle: "Spring DI",
              submittedAt: "2026-12-01T09:00:00Z",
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
      ),
    ),
    http.get(apiUrl(`/api/v1/projects/${P}/progress/history`), ({ request }) => {
      const url = new URL(request.url);
      requests.push(url.search);
      if (url.searchParams.get("cursor") === "next-1")
        return HttpResponse.json({
          items: [history("h3", "Opened the lesson “Entities”", "2026-11-28T08:00:00Z", T1)],
          nextCursor: null,
        });
      if (url.searchParams.get("type") === "HINT_USED")
        return HttpResponse.json({
          items: [
            {
              ...history("h9", "Used a hint in a quiz on “Spring DI”", "2026-12-01T09:30:00Z"),
              type: "HINT_USED",
            },
          ],
          nextCursor: null,
        });
      return HttpResponse.json({
        items: [
          history("h1", "Finished the lesson “Spring DI”", "2026-12-01T10:00:00Z", T1),
          history("h2", "Asked the tutor a question", "2026-12-01T09:00:00Z"),
        ],
        nextCursor: "next-1",
      });
    }),
  );
  return requests;
}

describe("ProgressPage", () => {
  it("shows topic progress, knowledge bands with evidence, recommendations and history", async () => {
    const requests = mockProgress();
    const { container } = renderWithProviders(<ProgressPage projectId={P} />);

    expect(
      await screen.findByRole("heading", { level: 1, name: "spring-petshop, Progress" }),
    ).toBeInTheDocument();
    expect(
      await screen.findByRole("progressbar", { name: "9 of 24 topics completed" }),
    ).toHaveAttribute("aria-valuenow", "9");
    expect(screen.getByText("Foundations")).toBeInTheDocument();
    expect(screen.getByText("5/5 ✓")).toBeInTheDocument();
    expect(screen.getByText(/4 quizzes taken · about 30 min of study/)).toBeInTheDocument();

    // Bands, not grades: grouped by band with their evidence; no percentages.
    const strong = await screen.findByRole("region", { name: "Strong" });
    expect(within(strong).getByText("Dependency injection")).toBeInTheDocument();
    expect(within(strong).getByText(/based on 6 answers \(2 AI-evaluated\)/)).toBeInTheDocument();
    const review = screen.getByRole("region", { name: "Needs review" });
    expect(within(review).getByText("Transactions")).toBeInTheDocument();
    expect(screen.getByRole("region", { name: "Not enough data" })).toHaveTextContent(
      "no graded answers yet",
    );
    expect(container.textContent).not.toMatch(/\d+%/);

    // The numeric estimate only appears in details, labelled approximate; disputes are visible.
    await userEvent.click(screen.getByRole("button", { name: "Details: Transactions" }));
    expect(await screen.findByText("Estimate (approximate): 0.3 of 1")).toBeInTheDocument();
    expect(screen.getByText("1 disputed answer is excluded.")).toBeInTheDocument();
    expect(screen.getByRole("link", { name: "Open the topic" })).toHaveAttribute(
      "href",
      `/projects/${P}/learn/topics/${T2}`,
    );
    await userEvent.keyboard("{Escape}");

    expect(
      screen.getByText("Review “Transactions”: your last 3 answers on it were mostly incorrect."),
    ).toBeInTheDocument();
    // The optional coach note is labelled as AI-generated (AE §7.2).
    expect(screen.getByText("Coach note · AI-generated:")).toBeInTheDocument();
    expect(
      screen.getByText("Go back over Transactions before starting a new topic."),
    ).toBeInTheDocument();
    expect(screen.getByRole("link", { name: "Go: Transactions" })).toHaveAttribute(
      "href",
      `/projects/${P}/learn/topics/${T2}`,
    );
    expect(screen.getByRole("link", { name: "Spring DI" })).toHaveAttribute(
      "href",
      `/projects/${P}/practice/attempts/at1`,
    );
    expect(screen.getByText("4/5 · 1 AI-evaluated")).toBeInTheDocument();

    // Learning history: grouped by day, cursor "Load more", filter by type.
    expect(
      await screen.findByRole("link", { name: "Finished the lesson “Spring DI”" }),
    ).toBeInTheDocument();
    expect(screen.getByText("Asked the tutor a question")).toBeInTheDocument();
    await userEvent.click(screen.getByRole("button", { name: "Load more" }));
    expect(await screen.findByText("Opened the lesson “Entities”")).toBeInTheDocument();
    expect(requests.some((q) => q.includes("cursor=next-1"))).toBe(true);
    await userEvent.selectOptions(screen.getByRole("combobox", { name: "Show" }), "HINT_USED");
    expect(await screen.findByText("Used a hint in a quiz on “Spring DI”")).toBeInTheDocument();
    expect(requests.some((q) => q.includes("type=HINT_USED"))).toBe(true);

    await expectNoA11yViolations(container);
  });

  it("asks for onboarding when there is no learning path (E20)", async () => {
    mockProgress({
      summary: {
        ...summary,
        pathId: null,
        overall: { completed: 0, total: 0, percent: 0 },
        modules: [],
      },
    });
    renderWithProviders(<ProgressPage projectId={P} />);
    expect(await screen.findByText("No learning path yet")).toBeInTheDocument();
    expect(screen.getByRole("link", { name: "Start onboarding" })).toHaveAttribute(
      "href",
      `/projects/${P}/learn`,
    );
  });

  it("explains empty practice and estimates (E21, E22)", async () => {
    mockProgress({
      mastery: { ...mastery, concepts: [concept("spring.tx", "Transactions", "NOT_ENOUGH_DATA")] },
      attempts: { items: [], page: 0, size: 5, totalItems: 0, totalPages: 0 },
      recommendations: [],
    });
    renderWithProviders(<ProgressPage projectId={P} />);
    expect(
      await screen.findByText("Answer a few quiz questions to see estimates"),
    ).toBeInTheDocument();
    expect(screen.getByRole("link", { name: "Go to Practice Lab" })).toHaveAttribute(
      "href",
      `/projects/${P}/practice`,
    );
    expect(await screen.findByText("No practice yet")).toBeInTheDocument();
    expect(
      screen.getByRole("link", { name: "Start a quiz for the next topic" }),
    ).toBeInTheDocument();
  });

  it("resets progress only after the project name is typed (AC-PR-04)", async () => {
    mockProgress();
    let body: unknown = null;
    server.use(
      http.post(apiUrl(`/api/v1/projects/${P}/progress/reset`), async ({ request }) => {
        body = await request.json();
        return new HttpResponse(null, { status: 204 });
      }),
    );
    renderWithProviders(<ProgressPage projectId={P} />);
    await screen.findByRole("heading", { level: 1, name: "spring-petshop, Progress" });
    await userEvent.click(screen.getByRole("button", { name: "More progress actions" }));
    await userEvent.click(await screen.findByRole("menuitem", { name: /Reset progress/ }));
    const dialog = await screen.findByRole("alertdialog");
    const confirm = within(dialog).getByRole("button", { name: "Reset progress" });
    expect(confirm).toBeDisabled();
    await userEvent.type(within(dialog).getByRole("textbox"), "spring-petshop");
    expect(confirm).toBeEnabled();
    await userEvent.click(confirm);
    await waitFor(() => expect(body).toEqual({ confirmName: "spring-petshop" }));
    expect(
      await screen.findByText(
        "Progress was reset. Your learning path, lessons and quizzes are still here.",
      ),
    ).toBeInTheDocument();
  });
});
