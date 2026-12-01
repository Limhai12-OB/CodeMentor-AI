import { screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { http, HttpResponse } from "msw";
import { describe, expect, it, vi } from "vitest";
import { apiUrl, server } from "@/test/msw";
import { expectNoA11yViolations, renderWithProviders } from "@/test/render";
import type { ModuleGraphView, ModuleNodeView } from "./api";
import { columnHeaders, edgeSides, layerColumns, layout, strokeWidth } from "./layout";
import { OverviewPage } from "./OverviewPage";

/** S3 Overview (FR-040…FR-047, AC-OV-01/02; states E2, E3, E16, E26) and the graph layout. */

vi.mock("next/navigation", () => ({
  usePathname: () => `/projects/${ID}`,
  useRouter: () => ({ push: vi.fn(), replace: vi.fn() }),
}));
// React Flow itself is mocked at the component level (TESTING_STRATEGY §9.2); E2E covers it.
vi.mock("./ModuleGraph", () => ({
  default: ({ graph, onOpen }: { graph: ModuleGraphView; onOpen: (m: ModuleNodeView) => void }) => (
    <div data-testid="module-graph">
      {graph.nodes.map((n) => (
        <button key={n.id} type="button" onClick={() => onOpen(n)}>
          graph node {n.label}
        </button>
      ))}
    </div>
  ),
}));

const ID = "0190a000-0000-7000-8000-000000000001";
const BASE = "spring-petshop/src/main/java/com/acme/petshop/";

const node = (
  id: string,
  label: string,
  layer: string,
  fileCount: number,
  centrality: number,
  fanIn = 0,
) => ({
  id,
  key: `com.acme.petshop.${label}`,
  label,
  layer,
  fileCount,
  loc: fileCount * 30,
  fanIn,
  fanOut: 1,
  centrality,
});
const graph: ModuleGraphView = {
  nodes: [
    node("m-web", "web", "CONTROLLER", 4, 0.1),
    node("m-svc", "service", "SERVICE", 4, 0.2, 1),
    node("m-repo", "repository", "REPOSITORY", 3, 0.25, 1),
    node("m-model", "model", "ENTITY", 5, 0.4, 4),
  ],
  edges: [
    { from: "m-web", to: "m-svc", weight: 13 },
    { from: "m-svc", to: "m-repo", weight: 11 },
    { from: "m-repo", to: "m-model", weight: 1 },
  ],
};
const symbol = (name: string, path: string) => ({
  id: `s-${name}`,
  kind: "CLASS",
  name,
  qualifiedName: `com.acme.petshop.${name}`,
  signature: null,
  fileId: `f-${name}`,
  path,
  startLine: 5,
  endLine: 20,
  roles: [],
  synthetic: false,
});

const status = (patch: Record<string, unknown> = {}, index: Record<string, unknown> = {}) => ({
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
    ...index,
  },
  diagnostics: { errors: 0, warnings: 1, byCode: [{ code: "PARSE_ERROR", count: 1 }] },
  ...patch,
});

const overview = (patch: Record<string, unknown> = {}) => ({
  technologies: [
    {
      name: "Java",
      category: "LANGUAGE",
      version: "21",
      confidence: "HIGH",
      evidence: [{ fileId: "p", path: "spring-petshop/pom.xml", line: 13, detail: null }],
    },
    {
      name: "Spring Boot",
      category: "FRAMEWORK",
      version: "3.4.1",
      confidence: "HIGH",
      evidence: [
        {
          fileId: "p",
          path: "spring-petshop/pom.xml",
          line: 6,
          detail: "parent spring-boot-starter-parent",
        },
      ],
    },
    {
      name: "Maven",
      category: "BUILD",
      version: null,
      confidence: "HIGH",
      evidence: [{ fileId: "p", path: "spring-petshop/pom.xml", line: 1, detail: null }],
    },
  ],
  structure: [
    {
      path: "spring-petshop/src",
      directory: true,
      role: "SOURCE",
      files: 23,
      loc: 700,
      languages: ["java", "properties"],
      ignoredFiles: 0,
      sensitiveFiles: 0,
    },
    {
      path: "spring-petshop/pom.xml",
      directory: false,
      role: "BUILD",
      files: 1,
      loc: 40,
      languages: ["xml"],
      ignoredFiles: 0,
      sensitiveFiles: 0,
    },
  ],
  modules: graph,
  entryPoints: [
    {
      kind: "SPRING_BOOT_APP",
      fileId: "f-app",
      path: `${BASE}PetshopApplication.java`,
      symbol: symbol("PetshopApplication", `${BASE}PetshopApplication.java`),
      detail: {},
    },
  ],
  routesCount: 2,
  routes: [
    {
      framework: "SPRING_MVC",
      httpMethod: "GET",
      path: "/api/owners",
      handler: null,
      fileId: "f-oc",
      filePath: `${BASE}web/OwnerController.java`,
      line: 22,
    },
    {
      framework: "SPRING_MVC",
      httpMethod: "POST",
      path: "/api/owners/{ownerId}/pets",
      handler: null,
      fileId: "f-pc",
      filePath: `${BASE}web/PetController.java`,
      line: 30,
    },
  ],
  keyComponents: [{ symbol: symbol("Pet", `${BASE}model/Pet.java`), value: 9 }],
  status: status(),
  complexity: {
    largestFiles: [{ fileId: "f-pet", path: `${BASE}model/Pet.java`, loc: 60 }],
    longestMethods: [
      {
        symbol: {
          ...symbol("addPet", `${BASE}service/PetService.java`),
          kind: "METHOD",
          qualifiedName: "com.acme.petshop.service.PetService#addPet(Long,Pet)",
        },
        value: 6,
      },
    ],
    mostComplexMethods: [],
    highestFanIn: [],
  },
  ...patch,
});

const project = (patch: Record<string, unknown> = {}) => ({
  id: ID,
  name: "spring-petshop",
  sourceType: "ZIP",
  status: "READY",
  source: {
    archiveSha256: "a".repeat(64),
    commitSha: null,
    originalFilename: "petshop.zip",
    ref: null,
    url: null,
  },
  sizeBytes: 20_000,
  diskUsageBytes: 40_000,
  createdAt: "2026-11-29T10:00:00Z",
  lastOpenedAt: null,
  analyzedAt: "2026-11-29T10:00:30Z",
  analysisRecommended: false,
  languages: [
    { language: "java", files: 22, loc: 700 },
    { language: "xml", files: 1, loc: 40 },
  ],
  counts: { files: 25, sourceFiles: 22, ignored: 2, sensitive: 1, binary: 0, withDiagnostics: 1 },
  focusPaths: [],
  activeJob: null,
  ...patch,
});

function handlers(o: object = overview(), p: object = project()) {
  server.use(
    http.get(apiUrl(`/api/v1/projects/${ID}`), () => HttpResponse.json(p)),
    http.post(
      apiUrl(`/api/v1/projects/${ID}/opened`),
      () => new HttpResponse(null, { status: 204 }),
    ),
    http.get(apiUrl(`/api/v1/projects/${ID}/overview`), () => HttpResponse.json(o)),
    http.get(apiUrl(`/api/v1/projects/${ID}/modules/m-svc/files`), () =>
      HttpResponse.json([
        {
          fileId: "f1",
          path: `${BASE}service/PetService.java`,
          language: "java",
          role: "SOURCE",
          loc: 30,
        },
        {
          fileId: "f2",
          path: `${BASE}service/OwnerService.java`,
          language: "java",
          role: "SOURCE",
          loc: 25,
        },
      ]),
    ),
  );
}

describe("graph layout", () => {
  it("orders layers left to right, tops every column and gives modules one width", () => {
    const placed = layout(graph);
    const x = (label: string) => placed.find((p) => p.node.label === label)!.x;
    expect([x("web"), x("service"), x("repository"), x("model")]).toEqual([0, 280, 560, 840]);
    expect(placed.every((p) => p.y === 0)).toBe(true); // one node per column: all on the top row
    expect(new Set(placed.map((p) => p.width))).toEqual(new Set([184])); // one width: no wrapping
    expect(columnHeaders(graph).map((h) => [h.layer, h.x, h.count])).toEqual([
      ["CONTROLLER", 0, 1],
      ["SERVICE", 280, 1],
      ["REPOSITORY", 560, 1],
      ["ENTITY", 840, 1],
    ]);
    expect(
      layerColumns([...graph.nodes, node("m-cfg", "config", "CONFIG", 1, 0.5)]).map((c) => c.layer),
    ).toEqual(["CONTROLLER", "SERVICE", "REPOSITORY", "ENTITY", "CONFIG"]);
    expect(strokeWidth(1, 13)).toBe(1);
    expect(strokeWidth(13, 13)).toBe(5);
    expect(strokeWidth(3, 1)).toBe(1.5);
  });

  it("attaches edges on the sides that face each other, so lines don't loop around", () => {
    const at = (x: number, y: number) => ({ node: graph.nodes[0], x, y, width: 184 });
    expect(edgeSides(at(0, 0), at(280, 76))).toEqual({ source: "right", target: "left" });
    expect(edgeSides(at(280, 0), at(0, 0))).toEqual({ source: "left", target: "right" });
    expect(edgeSides(at(0, 0), at(0, 76))).toEqual({ source: "bottom", target: "top" });
    expect(edgeSides(at(0, 76), at(0, 0))).toEqual({ source: "top", target: "bottom" });
    // Not neighbours: bow out to the right instead of crossing the modules in between.
    expect(edgeSides(at(0, 0), at(0, 228))).toEqual({ source: "right", target: "right" });
  });
});

describe("entry point labels", () => {
  const base = { fileId: "f", path: "app/src/server.js", symbol: null, detail: {} };
  it("names JS, npm and Java entry points readably", async () => {
    const { entryKind, entryName } = await import("./OverviewPage");
    expect(entryName({ ...base, kind: "SERVER_BOOTSTRAP" })).toBe("server.js");
    expect(entryKind({ ...base, kind: "SERVER_BOOTSTRAP" })).toBe("starts the server");
    expect(
      entryName({
        ...base,
        kind: "PACKAGE_JSON_SCRIPT",
        detail: { name: "dev", command: "next dev" },
      }),
    ).toBe("npm run dev");
    expect(entryKind({ ...base, kind: "NEXT_ROUTE", detail: { route: "/blog/:slug" } })).toBe(
      "Next.js route /blog/:slug",
    );
    const main = {
      ...symbol("main", "x"),
      kind: "METHOD",
      qualifiedName: "com.acme.App#main(String[])",
    };
    expect(entryName({ ...base, kind: "MAIN_METHOD", symbol: main })).toBe("App.main");
    expect(entryKind({ ...base, kind: "SOMETHING_NEW" })).toBe("something new");
  });
});

describe("Overview page", () => {
  it("shows the facts panels with evidence links, languages, entry points and structure", async () => {
    handlers();
    const { container } = renderWithProviders(<OverviewPage projectId={ID} />);
    expect(
      await screen.findByRole("heading", { level: 1, name: "spring-petshop" }),
    ).toBeInTheDocument();
    const tech = await screen.findByRole("region", { name: "Technologies" });
    expect(within(tech).getByText("Frameworks")).toBeInTheDocument();
    await userEvent.click(
      within(tech).getByRole("button", { name: "Spring Boot 3.4.1: show evidence" }),
    );
    const evidence = await screen.findByRole("link", { name: "spring-petshop/pom.xml:6" });
    expect(evidence).toHaveAttribute(
      "href",
      `/projects/${ID}/code?path=spring-petshop%2Fpom.xml&line=6&end=6`,
    );
    await userEvent.keyboard("{Escape}");

    const languages = screen.getByRole("region", { name: "Languages" });
    expect(within(languages).getByText("95%")).toBeInTheDocument(); // 700 of 740 lines
    expect(within(languages).getByText(/25 files · 740 lines of code/)).toBeInTheDocument();

    const start = screen.getByRole("region", { name: "Where to start" });
    expect(within(start).getByRole("link", { name: "PetshopApplication" })).toBeInTheDocument();
    expect(within(start).getByText("Spring Boot app")).toBeInTheDocument();
    await userEvent.click(within(start).getByRole("button", { name: "2 routes" }));
    expect(within(start).getByText("/api/owners/{ownerId}/pets")).toBeInTheDocument();
    expect(within(start).getByText(/used by 9 files/)).toBeInTheDocument();

    const structure = screen.getByRole("region", { name: "Project structure" });
    expect(within(structure).getByText("spring-petshop/src/")).toBeInTheDocument();
    expect(within(structure).getByText("23 files")).toBeInTheDocument();

    const status = screen.getByRole("region", { name: "Analysis status" });
    expect(within(status).getByText("Analyzed")).toBeInTheDocument();
    expect(within(status).getByText("Indexed (bge-m3:latest)")).toBeInTheDocument();
    expect(within(status).getByText(/PARSE_ERROR × 1/)).toBeInTheDocument();
    // Learning progress belongs to a later phase: no placeholder. The AI summary (FR-048) offers to generate.
    expect(screen.queryByText(/learning progress/i)).not.toBeInTheDocument();
    expect(await screen.findByRole("button", { name: /Generate summary/ })).toBeInTheDocument();
    await expectNoA11yViolations(container);
  });

  it("AC-OV-02: architecture graph and layers both open a module's files", async () => {
    handlers();
    renderWithProviders(<OverviewPage projectId={ID} />);
    const arch = await screen.findByRole("region", { name: "Architecture" });
    await userEvent.click(await within(arch).findByRole("button", { name: "graph node service" }));
    const sheet = await screen.findByRole("dialog");
    expect(within(sheet).getByText("Services · com.acme.petshop.service")).toBeInTheDocument();
    expect(await within(sheet).findByRole("link", { name: "PetService.java" })).toHaveAttribute(
      "href",
      `/projects/${ID}/code?path=${encodeURIComponent(`${BASE}service/PetService.java`)}`,
    );
    await userEvent.keyboard("{Escape}");
    await waitFor(() => expect(screen.queryByRole("dialog")).not.toBeInTheDocument());

    await userEvent.click(within(arch).getByRole("button", { name: "Layers" }));
    expect(within(arch).getByRole("button", { name: "Layers", pressed: true })).toBeInTheDocument();
    expect(within(arch).getByRole("heading", { name: "Repositories" })).toBeInTheDocument();
    await userEvent.click(
      within(arch).getByRole("button", {
        name: /^service 4 files · used by 1 · uses 1/,
      }),
    );
    expect(await screen.findByRole("dialog")).toBeInTheDocument();
  });

  it("re-index and re-analyze trigger analysis jobs", async () => {
    handlers();
    const bodies: unknown[] = [];
    server.use(
      http.post(apiUrl(`/api/v1/projects/${ID}/analysis`), async ({ request }) => {
        bodies.push(await request.json());
        return HttpResponse.json(
          { job: { id: "j", type: "REINDEX", status: "QUEUED" } },
          { status: 202 },
        );
      }),
    );
    renderWithProviders(<OverviewPage projectId={ID} />);
    const status = await screen.findByRole("region", { name: "Analysis status" });
    await userEvent.click(await within(status).findByRole("button", { name: "Re-index" }));
    await userEvent.click(within(status).getByRole("button", { name: "Re-analyze" }));
    await waitFor(() =>
      expect(bodies).toEqual([
        { mode: "INCREMENTAL", scope: "INDEX_ONLY" },
        { mode: "FULL", scope: "ANALYSIS_AND_INDEX" },
      ]),
    );
  });

  it("E2/E3: while analysis runs the header shows the stage stepper and panels show skeletons", async () => {
    const running = {
      id: "j1",
      type: "IMPORT_PIPELINE",
      status: "RUNNING",
      projectId: ID,
      stage: "ANALYZING",
      progress: 0.59,
      counters: {},
      message: "Analyzing source files…",
      error: null,
      resumable: false,
      createdAt: "2026-11-29T10:00:00Z",
      updatedAt: "2026-11-29T10:00:05Z",
      elapsedMs: 5000,
      etaMs: null,
      resultRef: null,
    };
    handlers(
      overview({
        technologies: [],
        structure: [],
        modules: { nodes: [], edges: [] },
        entryPoints: [],
        routes: [],
        routesCount: 0,
        keyComponents: [],
        status: status(
          {
            projectStatus: "ANALYZING",
            activeJob: running,
            analysis: {
              state: "RUNNING",
              analyzedAt: null,
              analyzerVersion: null,
              files: { parsed: 0, partial: 0, failed: 0, timeout: 0, skipped: 0 },
            },
          },
          {
            state: "NOT_STARTED",
            versionId: null,
            chunksTotal: 0,
            chunksEmbedded: 0,
            semanticCoverage: 0,
            lastIndexedAt: null,
          },
        ),
      }),
      project({ status: "ANALYZING" }),
    );
    renderWithProviders(<OverviewPage projectId={ID} />);
    expect(await screen.findByText("Analyzing project")).toBeInTheDocument();
    expect(screen.getByText("Analyzing source files…")).toBeInTheDocument();
    const tech = screen.getByRole("region", { name: "Technologies" });
    expect(
      within(tech).getByText((_, el) => el?.getAttribute("aria-busy") === "true"),
    ).toBeInTheDocument();
    const status2 = screen.getByRole("region", { name: "Analysis status" });
    expect(within(status2).getByRole("button", { name: "Re-index" })).toBeDisabled();
  });

  it("E16: incomplete embeddings offer Resume indexing", async () => {
    handlers(
      overview({
        status: status(
          {},
          {
            state: "BUILDING",
            chunksEmbedded: 0,
            semanticCoverage: 0,
            semanticAvailable: false,
            lastIndexedAt: null,
          },
        ),
      }),
    );
    renderWithProviders(<OverviewPage projectId={ID} />);
    const status2 = await screen.findByRole("region", { name: "Analysis status" });
    expect(
      await within(status2).findByText(
        "Analysis complete. Semantic search is unavailable until indexing finishes.",
      ),
    ).toBeInTheDocument();
    expect(within(status2).getByRole("button", { name: "Resume indexing" })).toBeEnabled();
  });

  it("E26: a deleted project", async () => {
    server.use(
      http.get(apiUrl(`/api/v1/projects/${ID}`), () =>
        HttpResponse.json(
          { status: 404, code: "PROJECT_NOT_FOUND", detail: "Project not found." },
          { status: 404 },
        ),
      ),
      http.post(
        apiUrl(`/api/v1/projects/${ID}/opened`),
        () => new HttpResponse(null, { status: 404 }),
      ),
      http.get(apiUrl(`/api/v1/projects/${ID}/overview`), () =>
        HttpResponse.json({ status: 404, code: "PROJECT_NOT_FOUND" }, { status: 404 }),
      ),
    );
    renderWithProviders(<OverviewPage projectId={ID} />);
    expect(await screen.findByText("This project doesn't exist anymore")).toBeInTheDocument();
  });
});
