import { fireEvent, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { http, HttpResponse } from "msw";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { apiUrl, server } from "@/test/msw";
import { expectNoA11yViolations, renderWithProviders } from "@/test/render";
import { LearnPage } from "./LearnPage";

/** S4 Learn: onboarding, generation progress (E10), Learning Map, status, history (E25). FR-051–061. */

const ID = "0190a000-0000-7000-8000-000000000001";
let search = new URLSearchParams();
vi.mock("next/navigation", () => ({
  usePathname: () => `/projects/${ID}/learn`,
  useRouter: () => ({ push: vi.fn(), replace: vi.fn() }),
  useSearchParams: () => search,
}));

const project = {
  id: ID,
  name: "petshop",
  sourceType: "ZIP",
  status: "READY",
  source: { archiveSha256: null, commitSha: null, originalFilename: "p.zip", ref: null, url: null },
  sizeBytes: 1,
  diskUsageBytes: 1,
  createdAt: "2026-11-29T10:00:00Z",
  lastOpenedAt: null,
  analyzedAt: null,
  analysisRecommended: false,
  languages: [],
  counts: { files: 1, sourceFiles: 1, ignored: 0, sensitive: 0, binary: 0, withDiagnostics: 0 },
  focusPaths: [],
  activeJob: null,
};
const profile = {
  level: "INTERMEDIATE",
  familiarity: [{ technology: "Spring Boot", rating: "BASIC" }],
  goal: null,
  focusPaths: [],
  detectedTechnologies: ["Java", "Spring Boot"],
};
const topic = (id: string, title: string, patch: Record<string, unknown> = {}) => ({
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
  ...patch,
});
const path = (patch: Record<string, unknown> = {}) => ({
  id: "p1",
  status: "ACTIVE",
  goal: null,
  createdAt: "2026-11-29T10:00:00Z",
  activatedAt: "2026-11-29T10:01:00Z",
  archivedAt: null,
  moduleCount: 2,
  topicCount: 3,
  completedTopics: 1,
  model: "qwen3:4b",
  estMinutesRemaining: 75,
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
        topic("t2", "Repositories", { position: 1, recommended: true, prerequisiteIds: ["t1"] }),
      ],
    },
    {
      id: "m2",
      pathId: "p1",
      position: 1,
      title: "Web layer",
      summary: null,
      progress: { completed: 0, total: 1 },
      topics: [
        topic("t3", "Transactions", {
          moduleId: "m2",
          optional: true,
          prerequisitesMet: false,
          prerequisiteIds: ["t2"],
        }),
      ],
    },
  ],
  ...patch,
});
const topicView = (id: string, title: string, patch: Record<string, unknown> = {}) => ({
  ...topic(id, title),
  pathId: "p1",
  description: `About ${title}.`,
  objectives: [`Explain ${title}`, `Identify ${title} in the code`],
  concepts: ["jpa.entity"],
  prerequisites: [],
  requiredBy: [],
  anchors: [
    {
      fileId: "f",
      path: "petshop/src/model/Pet.java",
      startLine: 5,
      endLine: 20,
      symbol: "com.acme.Pet",
      note: null,
      valid: true,
    },
  ],
  lesson: { exists: false, version: null, stale: false },
  practice: { quizzes: 0, bestBand: null },
  readOnly: false,
  ...patch,
});

function handlers(opts: { active?: unknown; paths?: unknown[] } = {}) {
  server.use(
    http.get(apiUrl(`/api/v1/projects/${ID}`), () => HttpResponse.json(project)),
    http.get(apiUrl(`/api/v1/projects/${ID}/learner-profile`), () => HttpResponse.json(profile)),
    http.get(apiUrl(`/api/v1/projects/${ID}/structure`), () =>
      HttpResponse.json([
        {
          path: "petshop/src",
          directory: true,
          role: "SOURCE",
          files: 20,
          loc: 500,
          languages: ["java"],
          ignoredFiles: 0,
          sensitiveFiles: 0,
        },
      ]),
    ),
    http.get(apiUrl(`/api/v1/projects/${ID}/learning-paths/active`), () =>
      opts.active === undefined
        ? HttpResponse.json(
            { status: 404, code: "PATH_NOT_FOUND", detail: "No path." },
            { status: 404 },
          )
        : HttpResponse.json(opts.active),
    ),
    http.get(apiUrl(`/api/v1/projects/${ID}/learning-paths`), () =>
      HttpResponse.json(opts.paths ?? []),
    ),
    http.get(apiUrl("/api/v1/topics/:id"), ({ params }) =>
      HttpResponse.json(
        params.id === "t2"
          ? topicView("t2", "Repositories", { recommended: true })
          : topicView(String(params.id), "Entities"),
      ),
    ),
  );
}

beforeEach(() => {
  search = new URLSearchParams();
});

describe("Learn page", () => {
  it("onboarding saves the profile and starts generation, then shows progress (FR-051, E10)", async () => {
    handlers();
    let saved: unknown = null;
    let started: unknown = null;
    let jobStatus = "RUNNING";
    server.use(
      http.put(apiUrl(`/api/v1/projects/${ID}/learner-profile`), async ({ request }) => {
        saved = await request.json();
        return HttpResponse.json(profile);
      }),
      http.post(apiUrl(`/api/v1/projects/${ID}/learning-paths`), async ({ request }) => {
        started = await request.json();
        return HttpResponse.json(
          { job: { id: "j1", type: "GENERATE_PATH", status: "QUEUED" }, pathId: "p9" },
          { status: 202 },
        );
      }),
      http.get(apiUrl("/api/v1/jobs/j1"), () =>
        HttpResponse.json({
          id: "j1",
          type: "GENERATE_PATH",
          status: jobStatus,
          projectId: ID,
          stage: "TOPICS",
          progress: 0.5,
          counters: {},
          message: "Writing topics for “Persistence” (2/4)…",
          error: null,
          resumable: false,
          createdAt: "2026-11-29T10:00:00Z",
          updatedAt: "2026-11-29T10:00:00Z",
          elapsedMs: 30000,
          etaMs: null,
          resultRef: null,
        }),
      ),
      http.get(apiUrl("/api/v1/jobs/j1/events"), () => new HttpResponse(null, { status: 404 })),
    );
    const { container } = renderWithProviders(<LearnPage projectId={ID} />);
    const form = await screen.findByRole("form", { name: "Learning profile" });
    await expectNoA11yViolations(container);
    await userEvent.click(within(form).getByRole("radio", { name: /Beginner/ }));
    const springRow = within(form).getByRole("radiogroup", {
      name: "Familiarity with Spring Boot",
    });
    await userEvent.click(within(springRow).getByRole("radio", { name: "Comfortable" }));
    await userEvent.click(within(form).getByRole("button", { name: "Understand the backend" }));
    await userEvent.click(within(form).getByRole("checkbox", { name: "petshop/src/" }));
    await userEvent.click(within(form).getByRole("button", { name: /Generate learning path/ }));
    await waitFor(() => expect(started).toEqual({ replaceActive: false }));
    expect(saved).toMatchObject({
      level: "BEGINNER",
      goal: "Understand the backend",
      focusPaths: ["petshop/src/"],
      familiarity: expect.arrayContaining([{ technology: "Spring Boot", rating: "COMFORTABLE" }]),
    });
    expect(await screen.findByText("Generating your learning path")).toBeInTheDocument();
    expect(screen.getByText("Writing topics for “Persistence” (2/4)…")).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Cancel generation" })).toBeInTheDocument();
    jobStatus = "RUNNING";
  });

  it("a failed generation explains why and offers to try again", async () => {
    handlers({
      paths: [
        {
          id: "p9",
          status: "GENERATING",
          goal: null,
          createdAt: "2026-11-29T10:00:00Z",
          activatedAt: null,
          archivedAt: null,
          moduleCount: 0,
          topicCount: 0,
          completedTopics: 0,
          model: null,
          generationJobId: "j2",
        },
      ],
    });
    server.use(
      http.get(apiUrl("/api/v1/jobs/j2"), () =>
        HttpResponse.json({
          id: "j2",
          type: "GENERATE_PATH",
          status: "FAILED",
          projectId: ID,
          stage: "OUTLINE",
          progress: 0.1,
          counters: {},
          message: null,
          error: {
            code: "INVALID_OUTPUT",
            detail: "The model's answer didn't match the expected format.",
            hint: "Choose another model.",
          },
          resumable: false,
          createdAt: "2026-11-29T10:00:00Z",
          updatedAt: "2026-11-29T10:00:00Z",
          elapsedMs: 1000,
          etaMs: null,
          resultRef: null,
        }),
      ),
    );
    renderWithProviders(<LearnPage projectId={ID} />);
    const alert = await screen.findByRole("alert");
    expect(alert).toHaveTextContent("Couldn't generate a learning path");
    expect(alert).toHaveTextContent("didn't match the expected format");
    expect(screen.getByRole("button", { name: /Try again/ })).toBeInTheDocument();
  });

  it("shows the map with recommended next, prerequisite highlighting, details and status changes with undo", async () => {
    handlers({ active: path() });
    const bodies: unknown[] = [];
    server.use(
      http.put(apiUrl("/api/v1/topics/:id/progress"), async ({ request, params }) => {
        bodies.push({ id: params.id, ...((await request.json()) as object) });
        return HttpResponse.json({
          topicId: params.id,
          status: "COMPLETED",
          source: "MANUAL",
          firstOpenedAt: null,
          completedAt: null,
          updatedAt: "2026-11-29T10:00:00Z",
        });
      }),
    );
    const { container } = renderWithProviders(<LearnPage projectId={ID} />);
    expect(
      await screen.findByText(/1\/3 topics · ~1h 15m left · generated with qwen3:4b/),
    ).toBeInTheDocument();
    const banner = screen.getByText(/Recommended next:/).closest("[role=status]") as HTMLElement;
    expect(within(banner).getByText("Repositories")).toBeInTheDocument();

    // Details of the recommended topic are open by default.
    const details = screen.getByRole("complementary", { name: "Topic details" });
    expect(
      await within(details).findByRole("heading", { name: "Repositories" }),
    ).toBeInTheDocument();
    expect(within(details).getByRole("link", { name: "Pet.java:5–20" })).toHaveAttribute(
      "href",
      `/projects/${ID}/code?path=${encodeURIComponent("petshop/src/model/Pet.java")}&line=5&end=20`,
    );
    // Lessons (Phase 7): the topic's lesson opens from the details panel. Quizzes arrive in Phase 8.
    expect(within(details).getByRole("link", { name: /Start lesson/ })).toHaveAttribute(
      "href",
      `/projects/${ID}/learn/topics/t2`,
    );
    expect(within(details).queryByRole("button", { name: /quiz/i })).not.toBeInTheDocument();

    // Hovering Transactions highlights its prerequisite (Repositories) and dims the rest. (The test
    // viewport is narrow, so the list view is the default: switch to the map.)
    await userEvent.click(screen.getByRole("button", { name: "Map" }));
    const transactions = screen.getByRole("button", { name: /Transactions/ });
    fireEvent.mouseEnter(transactions);
    expect(screen.getByRole("button", { name: /^Entities/ })).toHaveClass("opacity-60");
    expect(screen.getByRole("button", { name: /^Repositories/ })).not.toHaveClass("opacity-60");
    fireEvent.mouseLeave(transactions);

    await userEvent.click(within(details).getByRole("button", { name: "Mark complete" }));
    expect(await within(details).findByText(/Marked complete/)).toBeInTheDocument();
    await userEvent.click(within(details).getByRole("button", { name: "Undo" }));
    await waitFor(() =>
      expect(bodies).toEqual([
        { id: "t2", status: "COMPLETED" },
        { id: "t2", status: "NOT_STARTED" },
      ]),
    );
    await expectNoA11yViolations(container);
  });

  it("list view lists every topic with its attributes", async () => {
    handlers({ active: path() });
    renderWithProviders(<LearnPage projectId={ID} />);
    await userEvent.click(await screen.findByRole("button", { name: "List" }));
    expect(
      screen.getByText(
        /Not started · beginner · ~10 min · optional · recommended after its prerequisites/,
      ),
    ).toBeInTheDocument();
  });

  it("the Lessons view lists each topic's lesson state (P7-09)", async () => {
    handlers({ active: path() });
    server.use(
      http.get(apiUrl(`/api/v1/projects/${ID}/lessons`), () =>
        HttpResponse.json([
          {
            topicId: "t1",
            topicTitle: "Entities",
            moduleTitle: "Persistence",
            lessonStatus: "READY",
            topicStatus: "COMPLETED",
            version: 2,
          },
          {
            topicId: "t2",
            topicTitle: "Repositories",
            moduleTitle: "Persistence",
            lessonStatus: "NONE",
            topicStatus: "NOT_STARTED",
            version: null,
          },
        ]),
      ),
    );
    renderWithProviders(<LearnPage projectId={ID} />);
    await userEvent.click(await screen.findByRole("button", { name: "Lessons" }));
    const list = await screen.findByRole("region", { name: "Lessons" });
    expect(within(list).getByRole("link", { name: "Entities" })).toHaveAttribute(
      "href",
      `/projects/${ID}/learn/topics/t1`,
    );
    expect(list).toHaveTextContent("Ready · version 2 · Completed");
    expect(list).toHaveTextContent("Not generated yet · Not started");
  });

  it("regenerating asks for confirmation and replaces the active path (FR-061)", async () => {
    handlers({ active: path() });
    let started: unknown = null;
    server.use(
      http.put(apiUrl(`/api/v1/projects/${ID}/learner-profile`), () => HttpResponse.json(profile)),
      http.post(apiUrl(`/api/v1/projects/${ID}/learning-paths`), async ({ request }) => {
        started = await request.json();
        return HttpResponse.json(
          { job: { id: "j3", type: "GENERATE_PATH", status: "QUEUED" }, pathId: "p2" },
          { status: 202 },
        );
      }),
      http.get(apiUrl("/api/v1/jobs/j3"), () =>
        HttpResponse.json({
          id: "j3",
          type: "GENERATE_PATH",
          status: "QUEUED",
          projectId: ID,
          stage: null,
          progress: null,
          counters: {},
          message: null,
          error: null,
          resumable: false,
          createdAt: "2026-11-29T10:00:00Z",
          updatedAt: "2026-11-29T10:00:00Z",
          elapsedMs: 0,
          etaMs: null,
          resultRef: null,
        }),
      ),
      http.get(apiUrl("/api/v1/jobs/j3/events"), () => new HttpResponse(null, { status: 404 })),
    );
    renderWithProviders(<LearnPage projectId={ID} />);
    await userEvent.click(await screen.findByRole("button", { name: /Regenerate/ }));
    await userEvent.click(screen.getByRole("button", { name: /Generate new path/ }));
    const dialog = await screen.findByRole("alertdialog");
    expect(within(dialog).getByText("Replace your learning path?")).toBeInTheDocument();
    await userEvent.click(within(dialog).getByRole("button", { name: "Generate new path" }));
    await waitFor(() => expect(started).toEqual({ replaceActive: true }));
  });

  it("a learning link opens its topic and offers the way back to the code (P6-16)", async () => {
    const from = `/projects/${ID}/code?path=src%2FPetService.java&symbol=s1`;
    search = new URLSearchParams({ topic: "t3", from });
    handlers({ active: path() });
    renderWithProviders(<LearnPage projectId={ID} />);
    expect(await screen.findByRole("link", { name: "← Back to code" })).toHaveAttribute(
      "href",
      from,
    );
    const details = await screen.findByRole("complementary", { name: "Topic details" });
    expect(await within(details).findByRole("heading", { name: "Entities" })).toBeInTheDocument();
  });

  it("ignores a return path that doesn't point into this project's code", async () => {
    search = new URLSearchParams({ from: "https://evil.example/phish" });
    handlers({ active: path() });
    renderWithProviders(<LearnPage projectId={ID} />);
    await screen.findByText(/Recommended next:/);
    expect(screen.queryByRole("link", { name: "← Back to code" })).not.toBeInTheDocument();
  });

  it("E25: an archived path is read-only with a way back", async () => {
    search = new URLSearchParams({ path: "p0" });
    handlers({ active: path() });
    server.use(
      http.get(apiUrl("/api/v1/learning-paths/p0"), () =>
        HttpResponse.json(
          path({ id: "p0", status: "ARCHIVED", archivedAt: "2026-11-29T11:00:00Z" }),
        ),
      ),
      http.get(apiUrl("/api/v1/topics/:id"), ({ params }) =>
        HttpResponse.json(topicView(String(params.id), "Entities", { readOnly: true })),
      ),
    );
    renderWithProviders(<LearnPage projectId={ID} />);
    expect(await screen.findByText(/You're viewing an archived path/)).toBeInTheDocument();
    expect(screen.getByRole("link", { name: "Go to active path" })).toHaveAttribute(
      "href",
      `/projects/${ID}/learn`,
    );
    const details = screen.getByRole("complementary", { name: "Topic details" });
    expect(
      await within(details).findByText("This path is archived and read-only."),
    ).toBeInTheDocument();
    expect(
      within(details).queryByRole("button", { name: "Mark complete" }),
    ).not.toBeInTheDocument();
  });
});
