import { act, fireEvent, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { http, HttpResponse } from "msw";
import { useSyncExternalStore } from "react";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { apiUrl, server } from "@/test/msw";
import { expectNoA11yViolations, renderWithProviders } from "@/test/render";
import type { CodeViewerProps } from "./CodeViewer";
import { CodeWorkspace } from "./CodeWorkspace";
import { conceptNames } from "./ExplainTab";

/**
 * S5 Code Deep Dive (FR-071–FR-083; AC-DD-02/03/05, AC-IMP-09): explorer, viewer states, outline →
 * target, Explain streaming with citations and related code, selection toolbar, Chat and Info tabs.
 * Monaco is replaced by a stub (the real viewer is covered by e2e).
 */

const ID = "0190a000-0000-7000-8000-000000000001";
const FILE_ID = "0190a000-0000-7000-8000-0000000000f1";
const SERVICE = "src/PetService.java";

// --- URL as a tiny reactive store, so router.replace re-renders like the real router.
let search = new URLSearchParams();
const listeners = new Set<() => void>();
function setSearch(next: string) {
  search = new URLSearchParams(next);
  listeners.forEach((l) => l());
}
const push = vi.hoisted(() => vi.fn());
vi.mock("next/navigation", () => ({
  usePathname: () => `/projects/${ID}/code`,
  useRouter: () => ({
    push,
    replace: (url: string) => setSearch(url.slice(url.indexOf("?") + 1)),
  }),
  useSearchParams: () =>
    useSyncExternalStore(
      (l) => {
        listeners.add(l);
        return () => listeners.delete(l);
      },
      () => search,
    ),
}));

// --- Monaco stub: shows the text, exposes lenses and a way to select lines.
let lastViewer: CodeViewerProps | null = null;
vi.mock("./CodeViewer", () => ({
  CodeViewer: (p: CodeViewerProps) => {
    lastViewer = p;
    return (
      <div>
        <pre aria-label={`Content of ${p.path}`}>{p.content}</pre>
        <p data-testid="cited">{JSON.stringify(p.cited ?? [])}</p>
        {(p.lenses ?? []).map((l) => (
          <button key={l.id} type="button" onClick={() => p.onLens?.(l)}>
            ✦ Explain {l.name}
          </button>
        ))}
      </div>
    );
  },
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
  counts: { files: 3, sourceFiles: 1, ignored: 0, sensitive: 1, binary: 0, withDiagnostics: 0 },
  focusPaths: [],
  activeJob: null,
};
const node = (
  name: string,
  path: string,
  kind: "DIR" | "FILE",
  sensitive: string | null = null,
) => ({
  id: path,
  name,
  path,
  kind,
  childCount: kind === "DIR" ? 1 : null,
  language: kind === "FILE" ? "java" : null,
  role: null,
  sizeBytes: 10,
  children: null,
  truncated: false,
  flags: { ignored: null, sensitive, binary: false, parseStatus: "PARSED", hasDiagnostics: false },
});
const content = (path: string, patch: Record<string, unknown> = {}) => ({
  fileId: FILE_ID,
  path,
  language: "java",
  sizeBytes: 100,
  lineCount: 34,
  sha256: null,
  binary: false,
  tooLarge: false,
  sensitive: false,
  sensitiveReason: null,
  content:
    'class PetService {\n  String key = "«masked:AWS_ACCESS_KEY»";\n  Pet addPet(Long ownerId, Pet pet) {}\n}\n',
  maskedRanges: [{ line: 2, startCol: 16, endCol: 40, rule: "AWS_ACCESS_KEY" }],
  ...patch,
});
const outline = [
  {
    id: "s-class",
    fileId: FILE_ID,
    path: SERVICE,
    kind: "CLASS",
    name: "PetService",
    qualifiedName: "com.acme.PetService",
    signature: null,
    startLine: 1,
    endLine: 4,
    roles: ["SPRING_SERVICE"],
    synthetic: false,
    children: [
      {
        id: "s-add",
        fileId: FILE_ID,
        path: SERVICE,
        kind: "METHOD",
        name: "addPet",
        qualifiedName: "com.acme.PetService#addPet(Long, Pet)",
        signature: "Pet addPet(Long ownerId, Pet pet)",
        startLine: 3,
        endLine: 3,
        roles: [],
        synthetic: false,
        children: [],
      },
    ],
  },
];

function sse(events: [string, unknown][]) {
  const body = events.map(([e, d]) => `event: ${e}\ndata: ${JSON.stringify(d)}\n\n`).join("");
  return new HttpResponse(body, { headers: { "Content-Type": "text/event-stream" } });
}
const meta = {
  generationId: "g1",
  model: "gemma3:4b",
  fallbackUsed: false,
  taskType: "EXPLANATION",
  evidence: [
    {
      id: "E1",
      fileId: FILE_ID,
      path: SERVICE,
      startLine: 3,
      endLine: 3,
      symbol: "addPet",
      retrievedVia: "target",
    },
  ],
  relatedCode: [
    {
      symbolId: "s-find",
      name: "find",
      kind: "METHOD",
      relation: "CALLS",
      direction: "OUT",
      confidence: "NAME_MATCH",
      path: "src/OwnerService.java",
      line: 9,
    },
  ],
  limitedEvidence: false,
  cached: false,
};

function serve() {
  server.use(
    http.get(apiUrl(`/api/v1/projects/${ID}`), () => HttpResponse.json(project)),
    http.post(
      apiUrl(`/api/v1/projects/${ID}/opened`),
      () => new HttpResponse(null, { status: 204 }),
    ),
    http.get(apiUrl(`/api/v1/projects/${ID}/learner-profile`), () =>
      HttpResponse.json({
        level: "BEGINNER",
        familiarity: [],
        goal: null,
        focusPaths: [],
        detectedTechnologies: [],
      }),
    ),
    http.get(apiUrl(`/api/v1/projects/${ID}/files/tree`), ({ request }) => {
      const path = new URL(request.url).searchParams.get("path") ?? "";
      return HttpResponse.json(
        path === ""
          ? [node("src", "src", "DIR"), node(".env", ".env", "FILE", "FILENAME:.env")]
          : [node("PetService.java", SERVICE, "FILE")],
      );
    }),
    http.get(apiUrl(`/api/v1/projects/${ID}/files/content`), ({ request }) => {
      const path = new URL(request.url).searchParams.get("path") ?? "";
      return HttpResponse.json(
        path === ".env"
          ? content(".env", {
              sensitive: true,
              sensitiveReason: "FILENAME:.env",
              content: null,
              maskedRanges: [],
            })
          : content(path),
      );
    }),
    http.get(apiUrl(`/api/v1/projects/${ID}/files/outline`), () => HttpResponse.json(outline)),
    http.get(apiUrl(`/api/v1/projects/${ID}/chat/messages`), () =>
      HttpResponse.json({ items: [], nextCursor: null }),
    ),
  );
}

beforeEach(() => {
  search = new URLSearchParams();
  lastViewer = null;
  serve();
});

describe("Code workspace", () => {
  it("browses the tree with the keyboard and shows masked content (FR-015)", async () => {
    const { container } = renderWithProviders(<CodeWorkspace projectId={ID} />);
    const tree = await screen.findByRole("tree", { name: "Project files" });
    const src = await within(tree).findByRole("treeitem", { name: "src" });
    src.focus();
    await userEvent.keyboard("{ArrowRight}");
    await within(tree).findByRole("treeitem", { name: "PetService.java" });
    await userEvent.keyboard("{ArrowDown}{Enter}");
    expect(await screen.findByLabelText(`Content of ${SERVICE}`)).toHaveTextContent(
      "«masked:AWS_ACCESS_KEY»",
    );
    expect(screen.getByText("1 secret value(s) masked")).toBeInTheDocument();
    expect(search.get("path")).toBe(SERVICE);
    // The outline lists the declarations.
    const outlineNav = await screen.findByRole("region", { name: "Outline" });
    expect(within(outlineNav).getByRole("button", { name: /addPet/ })).toBeInTheDocument();
    await expectNoA11yViolations(container);
  });

  it("never shows a sensitive file and disables Explain with a reason (AC-IMP-09, AC-DD-05)", async () => {
    setSearch(`path=.env`);
    renderWithProviders(<CodeWorkspace projectId={ID} />);
    expect(await screen.findByText("Content hidden")).toBeInTheDocument();
    expect(screen.getByText(/FILENAME:.env/)).toBeInTheDocument();
    expect(screen.queryByLabelText("Content of .env")).not.toBeInTheDocument();
    const panel = screen.getByRole("complementary", { name: "Deep Dive" });
    expect(within(panel).getByRole("note")).toHaveTextContent("may contain secrets");
    expect(within(panel).queryByRole("button", { name: /Explain/ })).not.toBeInTheDocument();
  });

  it("explains a symbol chosen from a code lens, with citation chips, related code and sources (AC-DD-02)", async () => {
    let request: unknown = null;
    server.use(
      http.post(apiUrl(`/api/v1/projects/${ID}/explanations`), async ({ request: r }) => {
        request = await r.json();
        return sse([
          ["meta", meta],
          ["delta", { text: "## Purpose\nAdds a pet " }],
          ["delta", { text: `{{cite:${FILE_ID}:3-3}}.\n## Watch out for\nThe owner must exist.` }],
          [
            "done",
            {
              id: "x1",
              markdown: `## Purpose\nAdds a pet {{cite:${FILE_ID}:3-3}}.\n## Watch out for\nThe owner must exist.`,
              citations: [
                { marker: "m", fileId: FILE_ID, path: SERVICE, startLine: 3, endLine: 3 },
              ],
              outcome: "OK",
            },
          ],
        ]);
      }),
    );
    let lookup: URLSearchParams | null = null;
    server.use(
      http.get(
        apiUrl(`/api/v1/projects/${ID}/learning-paths/active/topics/lookup`),
        ({ request }) => {
          lookup = new URL(request.url).searchParams;
          return HttpResponse.json([
            {
              topicId: "t-tx",
              title: "Transactions in PetService",
              moduleTitle: "Persistence",
              status: "NOT_STARTED",
              matchedBy: "SYMBOL",
            },
          ]);
        },
      ),
    );
    setSearch(`path=${encodeURIComponent(SERVICE)}`);
    renderWithProviders(<CodeWorkspace projectId={ID} />);
    await userEvent.click(await screen.findByRole("button", { name: "✦ Explain addPet" }));
    expect(search.get("symbol")).toBe("s-add");
    const panel = screen.getByRole("complementary", { name: "Deep Dive" });
    expect(within(panel).getAllByText("addPet").length).toBeGreaterThan(0);
    // Depth defaults to the learner's level.
    expect(within(panel).getByRole("radio", { name: "Beginner" })).toHaveAttribute(
      "aria-checked",
      "true",
    );
    await userEvent.click(within(panel).getByRole("button", { name: /^Explain/ }));
    const chip = await within(panel).findByRole("button", {
      name: new RegExp(`, source: ${SERVICE} lines 3 to 3$`),
    });
    expect(request).toEqual({
      target: { type: "SYMBOL", symbolId: "s-add" },
      depth: "BEGINNER",
      regenerate: false,
    });
    expect(within(panel).getByText(/AI-generated · gemma3:4b/)).toBeInTheDocument();
    expect(within(panel).getByRole("heading", { name: "Watch out for" })).toBeInTheDocument();
    // Related code comes from facts, with confidence.
    const related = within(panel).getByRole("region", { name: "Related code" });
    expect(related).toHaveTextContent("Calls");
    expect(related).toHaveTextContent("find");
    expect(related).toHaveTextContent("inferred");
    expect(within(panel).getByText("1 source")).toBeInTheDocument();
    // The cited range is decorated in the editor; clicking the chip reveals it.
    await waitFor(() => expect(lastViewer?.cited).toEqual([{ startLine: 3, endLine: 3 }]));
    await userEvent.click(chip);
    expect(search.get("line")).toBe("3");
    expect(within(panel).getByRole("button", { name: /Regenerate/ })).toBeInTheDocument();
    // Learning links (P6-16): topics anchored to this symbol, with a way back to this view.
    const link = await within(panel).findByRole("link", { name: /Transactions in PetService/ });
    expect(link.getAttribute("href")).toMatch(
      new RegExp(`^/projects/${ID}/learn\\?topic=t-tx&from=%2Fprojects%2F${ID}%2Fcode%3F`),
    );
    expect(lookup!.get("symbolId")).toBe("s-add");
    expect(lookup!.get("path")).toBe(SERVICE);
  });

  it("Stop cancels on the server and keeps the partial answer, labelled Stopped (AC-DD-06)", async () => {
    const encoder = new TextEncoder();
    let controller: ReadableStreamDefaultController<Uint8Array> | null = null;
    let cancelled = false;
    const send = (e: string, d: unknown) =>
      controller?.enqueue(encoder.encode(`event: ${e}\ndata: ${JSON.stringify(d)}\n\n`));
    server.use(
      http.post(apiUrl(`/api/v1/projects/${ID}/explanations`), () => {
        const stream = new ReadableStream<Uint8Array>({
          start(c) {
            controller = c;
            send("meta", meta);
            send("delta", { text: "## Purpose\nAdds a pet to its" });
          },
        });
        return new HttpResponse(stream, { headers: { "Content-Type": "text/event-stream" } });
      }),
      http.post(apiUrl("/api/v1/generations/g1/cancel"), () => {
        cancelled = true;
        // Like the backend: the partial answer arrives as done/STOPPED, then the stream ends.
        send("done", {
          id: "x9",
          markdown: "## Purpose\nAdds a pet to its",
          citations: [],
          outcome: "STOPPED",
        });
        controller?.close();
        return new HttpResponse(null, { status: 202 });
      }),
    );
    setSearch(`path=${encodeURIComponent(SERVICE)}&symbol=s-add`);
    renderWithProviders(<CodeWorkspace projectId={ID} />);
    const panel = await screen.findByRole("complementary", { name: "Deep Dive" });
    await waitFor(() => expect(within(panel).getAllByText("addPet").length).toBeGreaterThan(0));
    await userEvent.click(within(panel).getByRole("button", { name: /^Explain/ }));
    expect(await within(panel).findByText(/Adds a pet to its/)).toBeInTheDocument();
    await userEvent.click(within(panel).getByRole("button", { name: "Stop" }));
    expect(await within(panel).findByText("Stopped.")).toBeInTheDocument();
    expect(cancelled).toBe(true);
    expect(within(panel).getByText(/Adds a pet to its/)).toBeInTheDocument();
    expect(within(panel).getByRole("button", { name: "Continue generating" })).toBeInTheDocument();
  });

  it("announces a cold model, then explains a failed generation with Try again (E7, E17)", async () => {
    const encoder = new TextEncoder();
    let controller: ReadableStreamDefaultController<Uint8Array> | null = null;
    const send = (e: string, d: unknown) =>
      controller?.enqueue(encoder.encode(`event: ${e}\ndata: ${JSON.stringify(d)}\n\n`));
    server.use(
      http.post(apiUrl(`/api/v1/projects/${ID}/explanations`), () => {
        const stream = new ReadableStream<Uint8Array>({
          start(c) {
            controller = c;
            send("meta", meta);
            send("loading", { model: "qwen2.5:7b" });
          },
        });
        return new HttpResponse(stream, { headers: { "Content-Type": "text/event-stream" } });
      }),
    );
    setSearch(`path=${encodeURIComponent(SERVICE)}&symbol=s-add`);
    renderWithProviders(<CodeWorkspace projectId={ID} />);
    const panel = await screen.findByRole("complementary", { name: "Deep Dive" });
    await waitFor(() => expect(within(panel).getAllByText("addPet").length).toBeGreaterThan(0));
    await userEvent.click(within(panel).getByRole("button", { name: /^Explain/ }));
    expect(
      await within(panel).findByText(
        "Loading qwen2.5:7b into memory… this can take up to 30 s the first time.",
      ),
    ).toBeInTheDocument();
    send("error", {
      status: 504,
      code: "AI_TIMEOUT",
      detail: "The model took too long to respond.",
      hint: "Try again, or use a smaller selection.",
      retryable: true,
    });
    (controller as ReadableStreamDefaultController<Uint8Array> | null)?.close();
    expect(
      await within(panel).findByText("The model took too long to respond."),
    ).toBeInTheDocument();
    expect(within(panel).getByText("Try again, or use a smaller selection.")).toBeInTheDocument();
    expect(within(panel).getByRole("button", { name: /Try again/i })).toBeInTheDocument();
    expect(within(panel).queryByText(/into memory/)).not.toBeInTheDocument();
  });

  it("selecting lines offers Explain selection, and refuses selections over 400 lines", async () => {
    setSearch(`path=${encodeURIComponent(SERVICE)}`);
    renderWithProviders(<CodeWorkspace projectId={ID} />);
    await screen.findByLabelText(`Content of ${SERVICE}`);
    act(() => lastViewer?.onSelection?.({ startLine: 2, endLine: 3, top: 10, left: 10 }));
    const toolbar = screen.getByRole("toolbar", { name: "Selection" });
    await userEvent.click(within(toolbar).getByRole("button", { name: /Explain selection/ }));
    const panel = screen.getByRole("complementary", { name: "Deep Dive" });
    expect(within(panel).getByText("PetService.java:2–3")).toBeInTheDocument();
    expect(search.get("line")).toBe("2");
    expect(search.get("end")).toBe("3");

    act(() => lastViewer?.onSelection?.({ startLine: 1, endLine: 450, top: 10, left: 10 }));
    expect(screen.getByRole("toolbar", { name: "Selection" })).toHaveTextContent(
      "Selection too large (450 lines). Choose a symbol.",
    );
  });

  it("limited evidence and stale cached answers are labelled", async () => {
    server.use(
      http.post(apiUrl(`/api/v1/projects/${ID}/explanations`), () =>
        sse([
          ["meta", { ...meta, limitedEvidence: true, cached: true, stale: true, relatedCode: [] }],
          ["done", { id: "x1", markdown: "Not much to go on.", citations: [], outcome: "OK" }],
        ]),
      ),
    );
    setSearch(`path=${encodeURIComponent(SERVICE)}`);
    renderWithProviders(<CodeWorkspace projectId={ID} />);
    const panel = await screen.findByRole("complementary", { name: "Deep Dive" });
    await userEvent.click(await within(panel).findByRole("button", { name: /^Explain/ }));
    expect(
      await within(panel).findByText(
        "Limited evidence in this project. Treat this answer with caution.",
      ),
    ).toBeInTheDocument();
    expect(within(panel).getByText(/may be outdated/)).toBeInTheDocument();
    expect(within(panel).getByText(/· saved answer/)).toBeInTheDocument();
  });

  it("Ask follow-up carries the target into the Chat tab and streams the answer", async () => {
    let chatBody: unknown = null;
    server.use(
      http.post(apiUrl(`/api/v1/projects/${ID}/explanations`), () =>
        sse([
          ["meta", meta],
          ["done", { id: "x1", markdown: "Adds a pet.", citations: [], outcome: "OK" }],
        ]),
      ),
      http.post(apiUrl(`/api/v1/projects/${ID}/chat/messages`), async ({ request }) => {
        chatBody = await request.json();
        return sse([
          ["meta", { ...meta, taskType: "TUTOR_CHAT", relatedCode: [] }],
          ["delta", { text: "Because the owner is looked up first." }],
          [
            "done",
            {
              id: "c1",
              markdown: "Because the owner is looked up first.",
              citations: [],
              outcome: "OK",
            },
          ],
        ]);
      }),
    );
    setSearch(`path=${encodeURIComponent(SERVICE)}&symbol=s-add`);
    renderWithProviders(<CodeWorkspace projectId={ID} />);
    const panel = await screen.findByRole("complementary", { name: "Deep Dive" });
    await waitFor(() => expect(within(panel).getAllByText("addPet").length).toBeGreaterThan(0));
    await userEvent.click(within(panel).getByRole("button", { name: /^Explain/ }));
    await userEvent.click(await within(panel).findByRole("button", { name: /Ask follow-up/ }));
    expect(search.get("panel")).toBe("chat");
    expect(within(panel).getByText(/About:/)).toHaveTextContent("About: addPet");
    await userEvent.type(
      within(panel).getByRole("textbox", { name: "Ask the tutor" }),
      "Why the lookup?{Enter}",
    );
    await waitFor(() =>
      expect(chatBody).toEqual({ content: "Why the lookup?", context: { symbolId: "s-add" } }),
    );
  });

  it("Ctrl/Cmd-click opens the definition, or says none was found (FR-074)", async () => {
    server.use(
      http.get(apiUrl(`/api/v1/projects/${ID}/definition`), ({ request }) => {
        const line = new URL(request.url).searchParams.get("line");
        return line === "3"
          ? HttpResponse.json({
              path: "src/Pet.java",
              fileId: FILE_ID,
              startLine: 5,
              endLine: 30,
              symbolId: "s-pet",
            })
          : HttpResponse.json(
              { status: 404, code: "DEFINITION_NOT_FOUND", detail: "No definition." },
              { status: 404 },
            );
      }),
    );
    setSearch(`path=${encodeURIComponent(SERVICE)}`);
    renderWithProviders(<CodeWorkspace projectId={ID} />);
    await screen.findByLabelText(`Content of ${SERVICE}`);
    act(() => lastViewer?.onDefinition?.({ line: 1, column: 7 }));
    expect(await screen.findByRole("status")).toHaveTextContent(
      "No definition found in this project for that name.",
    );
    act(() => lastViewer?.onDefinition?.({ line: 3, column: 3 }));
    await waitFor(() => expect(search.get("path")).toBe("src/Pet.java"));
    expect(search.get("line")).toBe("5");
    expect(search.get("symbol")).toBe("s-pet");
  });

  it("the editor context menu explains, shows relations, and finds references", async () => {
    setSearch(`path=${encodeURIComponent(SERVICE)}`);
    renderWithProviders(<CodeWorkspace projectId={ID} />);
    await screen.findByLabelText(`Content of ${SERVICE}`);
    await screen.findByRole("region", { name: "Outline" });
    act(() =>
      lastViewer?.onContextAction?.("explain-symbol", {
        line: 3,
        column: 5,
        word: "addPet",
        selection: null,
      }),
    );
    expect(search.get("symbol")).toBe("s-add");
    expect(search.get("panel")).toBe("explain");
    act(() =>
      lastViewer?.onContextAction?.("show-relations", {
        line: 3,
        column: 5,
        word: "addPet",
        selection: null,
      }),
    );
    expect(search.get("panel")).toBe("info");
    act(() =>
      lastViewer?.onContextAction?.("explain-selection", {
        line: 2,
        column: 1,
        word: null,
        selection: { startLine: 2, endLine: 3 },
      }),
    );
    expect(search.get("line")).toBe("2");
    expect(search.get("end")).toBe("3");
    expect(search.get("symbol")).toBeNull();
    act(() =>
      lastViewer?.onContextAction?.("find-references", {
        line: 3,
        column: 5,
        word: "addPet",
        selection: null,
      }),
    );
    expect(push).toHaveBeenCalledWith(`/projects/${ID}/search?q=addPet`);
  });

  it("the Info tab shows deterministic facts with relation confidence", async () => {
    server.use(
      http.get(apiUrl(`/api/v1/projects/${ID}/symbols/s-add`), () =>
        HttpResponse.json({
          id: "s-add",
          fileId: FILE_ID,
          path: SERVICE,
          kind: "METHOD",
          name: "addPet",
          qualifiedName: "com.acme.PetService#addPet(Long, Pet)",
          signature: "Pet addPet(Long ownerId, Pet pet)",
          startLine: 3,
          endLine: 3,
          annotations: [{ name: "Transactional", line: 2, values: {} }],
          modifiers: ["public"],
          roles: [],
          routes: [],
          doc: "Adds a pet.",
          loc: 1,
          complexity: 1,
          parent: null,
          relationCounts: {},
        }),
      ),
      http.get(apiUrl(`/api/v1/projects/${ID}/symbols/s-add/relations`), () =>
        HttpResponse.json([
          {
            id: "r1",
            kind: "CALLS",
            direction: "OUT",
            confidence: "NAME_MATCH",
            sourceLine: 3,
            target: {
              symbol: {
                id: "s-find",
                kind: "METHOD",
                name: "find",
                qualifiedName: "x#find",
                signature: null,
                fileId: FILE_ID,
                path: "src/OwnerService.java",
                startLine: 9,
                endLine: 9,
                roles: [],
                synthetic: false,
              },
              external: null,
              unresolved: null,
              candidates: null,
            },
          },
        ]),
      ),
    );
    setSearch(`path=${encodeURIComponent(SERVICE)}&symbol=s-add&panel=info`);
    renderWithProviders(<CodeWorkspace projectId={ID} />);
    const panel = await screen.findByRole("complementary", { name: "Deep Dive" });
    expect(await within(panel).findByText("Pet addPet(Long ownerId, Pet pet)")).toBeInTheDocument();
    expect(within(panel).getByText("@Transactional")).toBeInTheDocument();
    const relations = within(panel).getByRole("region", { name: "Relations" });
    expect(relations).toHaveTextContent("find");
    expect(relations).toHaveTextContent("inferred");
    fireEvent.click(within(relations).getByRole("button", { name: "find" }));
    expect(search.get("path")).toBe("src/OwnerService.java");
  });
});

describe("conceptNames", () => {
  it("reads the bold names under the Concepts heading only", () => {
    const md =
      "## Purpose\n- **Not this**: no\n## Concepts\n- **Transactions**: all or nothing\n* **Dependency injection:** wiring\n## Watch out for\n- **Nope**";
    expect(conceptNames(md)).toEqual(["Transactions", "Dependency injection"]);
    expect(conceptNames("no sections")).toEqual([]);
  });
});
