import { screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { http, HttpResponse } from "msw";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { apiUrl, server } from "@/test/msw";
import { expectNoA11yViolations, renderWithProviders } from "@/test/render";
import { SearchPage } from "./SearchPage";

/** S5a Search (FR-036, FR-037; states E4, E11, E12, E16; keyboard per IS §3.2). */

const ID = "0190a000-0000-7000-8000-000000000001";
const replace = vi.fn();
const push = vi.fn();
let search = new URLSearchParams();
vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace, push }),
  usePathname: () => `/projects/${ID}/search`,
  useSearchParams: () => search,
}));

const project = {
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
  languages: [
    { language: "java", files: 20, loc: 900 },
    { language: "markdown", files: 1, loc: 5 },
  ],
  counts: { files: 25, sourceFiles: 21, ignored: 0, sensitive: 0 },
  focusPaths: [],
  activeJob: null,
};

const status = (index: Partial<Record<string, unknown>> = {}, activeJob: unknown = null) => ({
  projectStatus: "READY",
  activeJob,
  analysis: {
    state: "DONE",
    analyzedAt: "2026-11-29T10:00:00Z",
    analyzerVersion: "java-1",
    files: { parsed: 20, partial: 1, failed: 0, timeout: 0, skipped: 0 },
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
    ignoredFiles: 0,
    sensitiveFiles: 1,
    lastIndexedAt: "2026-11-29T10:01:00Z",
    ...index,
  },
  diagnostics: { errors: 0, warnings: 1, byCode: [{ code: "PARSE_ERROR", count: 1 }] },
});

const BASE = "spring-petshop/src/main/java/com/acme/petshop/";
const result = (n: number, patch: Record<string, unknown> = {}) => ({
  chunkId: `c${n}`,
  fileId: `f${n}`,
  path: `${BASE}service/File${n}.java`,
  startLine: 10,
  endLine: 12,
  symbol: { id: `s${n}`, name: `method${n}`, kind: "METHOD" },
  language: "java",
  snippet: "public List<Pet> petsOf(Long ownerId) {\n  return pets.findByOwnerId(ownerId);\n}",
  highlights: [{ line: 10, startCol: 18, endCol: 22 }],
  score: 0.03,
  matchType: "BOTH",
  ...patch,
});
const response = (items: unknown[], patch: Record<string, unknown> = {}) => ({
  items,
  page: 0,
  size: 20,
  totalItems: items.length,
  totalPages: 1,
  effectiveMode: "HYBRID",
  semanticCoverage: 1,
  ...patch,
});
const fileContent = (path: string) => ({
  fileId: "f",
  path,
  language: "java",
  lineCount: 14,
  sizeBytes: 300,
  sha256: "a".repeat(64),
  sensitive: false,
  sensitiveReason: null,
  binary: false,
  tooLarge: false,
  ignored: null,
  encoding: "UTF-8",
  content: Array.from({ length: 14 }, (_, i) => `line ${i + 1} of ${path.split("/").pop()}`).join(
    "\n",
  ),
  maskedRanges: [],
  diagnostics: [],
});

let searchBodies: Record<string, unknown>[] = [];

function handlers(opts: { search?: () => Response; status?: unknown } = {}) {
  server.use(
    http.get(apiUrl(`/api/v1/projects/${ID}`), () => HttpResponse.json(project)),
    http.get(apiUrl(`/api/v1/projects/${ID}/analysis/status`), () =>
      HttpResponse.json(opts.status ?? status()),
    ),
    http.post(apiUrl(`/api/v1/projects/${ID}/search`), async ({ request }) => {
      searchBodies.push((await request.json()) as Record<string, unknown>);
      return opts.search
        ? opts.search()
        : HttpResponse.json(response([result(1), result(2), result(3)]));
    }),
    http.get(apiUrl(`/api/v1/projects/${ID}/files/content`), ({ request }) =>
      HttpResponse.json(fileContent(new URL(request.url).searchParams.get("path") ?? "")),
    ),
  );
}

beforeEach(() => {
  search = new URLSearchParams();
  replace.mockReset();
  push.mockReset();
  searchBodies = [];
});

describe("Search page", () => {
  it("explains how to search before a query and writes the query to the URL", async () => {
    handlers();
    renderWithProviders(<SearchPage projectId={ID} />);
    expect(screen.getByText(/Press Enter to search/)).toBeInTheDocument();
    await userEvent.type(screen.getByLabelText("Search query"), "pets of owner{Enter}");
    expect(replace).toHaveBeenCalledWith(`/projects/${ID}/search?q=pets+of+owner`, {
      scroll: false,
    });
    expect(searchBodies).toHaveLength(0); // nothing is sent until the URL holds the query
  });

  it("shows results with highlights and match types, previews the selection, and moves with the keyboard", async () => {
    search = new URLSearchParams({ q: "petsOf", lang: "java" });
    handlers();
    const { container } = renderWithProviders(<SearchPage projectId={ID} />);
    const list = await screen.findByRole("listbox", { name: "Results" });
    const options = within(list).getAllByRole("option");
    expect(options).toHaveLength(3);
    expect(options[0]).toHaveAttribute("aria-selected", "true");
    expect(within(options[0]).getByText("Keyword + semantic")).toBeInTheDocument();
    expect(within(options[0]).getByText("pets", { selector: "mark" })).toBeInTheDocument();
    expect(searchBodies[0]).toMatchObject({
      query: "petsOf",
      mode: "HYBRID",
      filters: { languages: ["java"], pathPrefix: null, roles: null, symbolKinds: null },
      page: 0,
      size: 20,
    });
    // Preview of the first result, with the range marked.
    expect(
      await screen.findByLabelText(/Content of .*File1\.java, lines 10 to 12 marked/),
    ).toBeInTheDocument();

    list.focus();
    await userEvent.keyboard("{ArrowDown}");
    expect(options[1]).toHaveAttribute("aria-selected", "true");
    expect(list).toHaveAttribute("aria-activedescendant", "result-c2");
    expect(await screen.findByLabelText(/Content of .*File2\.java/)).toBeInTheDocument();
    await userEvent.keyboard("{Meta>}{Enter}{/Meta}");
    expect(push).toHaveBeenCalledWith(
      `/projects/${ID}/files?path=${encodeURIComponent(`${BASE}service/File2.java`)}&from=10&to=12`,
    );
    await userEvent.keyboard("{Enter}");
    expect(screen.getByRole("region", { name: "Preview" })).toHaveFocus();
    expect(screen.getByRole("link", { name: /Open in Files/ })).toHaveAttribute(
      "href",
      `/projects/${ID}/files?path=${encodeURIComponent(`${BASE}service/File2.java`)}&from=10&to=12`,
    );
    await expectNoA11yViolations(container);
  });

  it("changes mode and filters through the URL", async () => {
    search = new URLSearchParams({ q: "pets" });
    handlers();
    renderWithProviders(<SearchPage projectId={ID} />);
    await screen.findByRole("listbox", { name: "Results" });
    await userEvent.click(screen.getByRole("button", { name: "Keyword", pressed: false }));
    expect(replace).toHaveBeenLastCalledWith(`/projects/${ID}/search?q=pets&mode=KEYWORD`, {
      scroll: false,
    });
    await userEvent.selectOptions(screen.getByLabelText("Role"), "TEST");
    expect(replace).toHaveBeenLastCalledWith(`/projects/${ID}/search?q=pets&role=TEST`, {
      scroll: false,
    });
    await userEvent.type(screen.getByLabelText("Path starts with"), "src/web{Enter}");
    expect(replace).toHaveBeenLastCalledWith(`/projects/${ID}/search?q=pets&path=src%2Fweb`, {
      scroll: false,
    });
  });

  it("loads more results on request", async () => {
    search = new URLSearchParams({ q: "pet" });
    let call = 0;
    handlers({
      search: () => {
        call++;
        return HttpResponse.json(
          call === 1
            ? response([result(1)], { totalItems: 2, totalPages: 2, size: 1 })
            : response([result(2)], { page: 1, totalItems: 2, totalPages: 2, size: 1 }),
        );
      },
    });
    renderWithProviders(<SearchPage projectId={ID} />);
    await userEvent.click(await screen.findByRole("button", { name: "Load more results" }));
    await waitFor(() =>
      expect(
        within(screen.getByRole("listbox", { name: "Results" })).getAllByRole("option"),
      ).toHaveLength(2),
    );
    expect(searchBodies[1]).toMatchObject({ page: 1 });
    expect(screen.queryByRole("button", { name: "Load more results" })).not.toBeInTheDocument();
  });

  it("E11: no matches offers clearing filters and keyword mode", async () => {
    search = new URLSearchParams({ q: "payment gateway", kind: "METHOD" });
    handlers({ search: () => HttpResponse.json(response([])) });
    renderWithProviders(<SearchPage projectId={ID} />);
    expect(await screen.findByText("No matches for “payment gateway”")).toBeInTheDocument();
    await userEvent.click(screen.getByRole("button", { name: "Clear filters" }));
    expect(replace).toHaveBeenLastCalledWith(`/projects/${ID}/search?q=payment+gateway`, {
      scroll: false,
    });
    await userEvent.click(screen.getByRole("button", { name: "Switch to keyword" }));
    expect(replace).toHaveBeenLastCalledWith(
      `/projects/${ID}/search?q=payment+gateway&mode=KEYWORD&kind=METHOD`,
      { scroll: false },
    );
  });

  it("E12: a failed search shows the reason and retries", async () => {
    search = new URLSearchParams({ q: "pets" });
    let fail = true;
    handlers({
      search: () =>
        fail
          ? HttpResponse.json(
              {
                status: 500,
                code: "INTERNAL_ERROR",
                detail: "Something went wrong on our side.",
                correlationId: "cid-1",
              },
              { status: 500 },
            )
          : HttpResponse.json(response([result(1)])),
    });
    renderWithProviders(<SearchPage projectId={ID} />);
    const alert = await screen.findByRole("alert");
    expect(within(alert).getByText("Search failed")).toBeInTheDocument();
    expect(within(alert).getByText("Something went wrong on our side.")).toBeInTheDocument();
    fail = false;
    await userEvent.click(within(alert).getByRole("button", { name: /Try again/ }));
    expect(await screen.findByRole("listbox", { name: "Results" })).toBeInTheDocument();
  });

  it("shows that search waits for analysis when the project has no index yet", async () => {
    search = new URLSearchParams({ q: "pets" });
    handlers({
      search: () =>
        HttpResponse.json(
          {
            status: 409,
            code: "PROJECT_NOT_READY",
            detail: "This project has no search index yet.",
          },
          { status: 409 },
        ),
    });
    renderWithProviders(<SearchPage projectId={ID} />);
    expect(
      await screen.findByText("Search is available once analysis finishes"),
    ).toBeInTheDocument();
    expect(screen.getByRole("link", { name: "Explore files" })).toHaveAttribute(
      "href",
      `/projects/${ID}/files`,
    );
  });

  it("E4: semantic index still building", async () => {
    search = new URLSearchParams({ q: "pets" });
    handlers({
      status: status(
        { state: "BUILDING", chunksEmbedded: 16, semanticCoverage: 0.64, lastIndexedAt: null },
        { id: "j1", type: "REINDEX", status: "RUNNING" },
      ),
      search: () => HttpResponse.json(response([result(1)], { semanticCoverage: 0.64 })),
    });
    renderWithProviders(<SearchPage projectId={ID} />);
    expect(
      await screen.findByText(
        "Semantic search is 64% ready. Keyword results are shown for the rest.",
      ),
    ).toBeInTheDocument();
    expect(await screen.findByText(/semantic index 64%/)).toBeInTheDocument();
  });

  it("E16: embedding failed offers to resume indexing", async () => {
    search = new URLSearchParams({ q: "pets" });
    let triggered: unknown = null;
    handlers({
      status: status({
        state: "BUILDING",
        chunksEmbedded: 0,
        semanticCoverage: 0,
        semanticAvailable: false,
      }),
      search: () =>
        HttpResponse.json(
          response([result(1)], { effectiveMode: "KEYWORD_ONLY", semanticCoverage: 0 }),
        ),
    });
    server.use(
      http.post(apiUrl(`/api/v1/projects/${ID}/analysis`), async ({ request }) => {
        triggered = await request.json();
        return HttpResponse.json(
          { job: { id: "j2", type: "REINDEX", status: "QUEUED" } },
          { status: 202 },
        );
      }),
    );
    renderWithProviders(<SearchPage projectId={ID} />);
    expect(
      await screen.findByText(
        "Analysis is complete, but semantic search is unavailable until indexing finishes.",
      ),
    ).toBeInTheDocument();
    await userEvent.click(screen.getByRole("button", { name: "Resume indexing" }));
    await waitFor(() => expect(triggered).toEqual({ mode: "INCREMENTAL", scope: "INDEX_ONLY" }));
  });

  it("says when results are keyword-only because semantic search is unavailable", async () => {
    search = new URLSearchParams({ q: "pets", mode: "SEMANTIC" });
    handlers({
      search: () => HttpResponse.json(response([result(1)], { effectiveMode: "KEYWORD_ONLY" })),
    });
    renderWithProviders(<SearchPage projectId={ID} />);
    expect(
      await screen.findByText(/Semantic search isn't available right now/),
    ).toBeInTheDocument();
    expect(screen.getByText(/keyword only/)).toBeInTheDocument();
  });

  it("E26: a deleted project", async () => {
    server.use(
      http.get(apiUrl(`/api/v1/projects/${ID}`), () =>
        HttpResponse.json(
          { status: 404, code: "PROJECT_NOT_FOUND", detail: "Project not found." },
          { status: 404 },
        ),
      ),
      http.get(apiUrl(`/api/v1/projects/${ID}/analysis/status`), () =>
        HttpResponse.json({ status: 404, code: "PROJECT_NOT_FOUND" }, { status: 404 }),
      ),
    );
    renderWithProviders(<SearchPage projectId={ID} />);
    expect(await screen.findByText("This project doesn't exist anymore")).toBeInTheDocument();
  });
});
