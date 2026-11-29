import { screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { http, HttpResponse } from "msw";
import { describe, expect, it } from "vitest";
import { apiUrl, server } from "@/test/msw";
import { expectNoA11yViolations, renderWithProviders } from "@/test/render";
import { ProjectFiles } from "./ProjectFiles";
import { ProjectsPage } from "./ProjectsPage";

/** S1a My Projects, project files page and FileTree (FR-015, FR-016, FR-019; AC-IMP-09, AC-IMP-11). */

const ID = "0190a000-0000-7000-8000-000000000001";
const project = {
  id: ID,
  name: "petshop",
  sourceType: "ZIP",
  status: "READY",
  primaryLanguages: ["java"],
  sizeBytes: 1000,
  diskUsageBytes: 4096,
  createdAt: "2026-11-29T10:00:00Z",
  lastOpenedAt: null,
  learning: null,
  activeJob: null,
};
const page = (items: unknown[]) =>
  HttpResponse.json({ items, page: 0, size: 100, totalItems: items.length, totalPages: 1 });
const node = (
  name: string,
  path: string,
  kind: "DIR" | "FILE",
  flags: Partial<{ ignored: string | null; sensitive: string | null }> = {},
) => ({
  id: path,
  name,
  path,
  kind,
  childCount: kind === "DIR" ? 1 : null,
  language: null,
  role: null,
  sizeBytes: 10,
  children: null,
  truncated: false,
  flags: {
    ignored: null,
    sensitive: null,
    binary: false,
    parseStatus: "NOT_APPLICABLE",
    hasDiagnostics: false,
    ...flags,
  },
});
const content = (path: string, patch: Record<string, unknown> = {}) => ({
  fileId: path,
  path,
  language: "java",
  lineCount: 2,
  sizeBytes: 40,
  sha256: "a".repeat(64),
  sensitive: false,
  sensitiveReason: null,
  binary: false,
  tooLarge: false,
  content: 'class App {\n  String k = "«masked:AWS_ACCESS_KEY»";',
  maskedRanges: [{ line: 2, startCol: 14, endCol: 34, rule: "AWS_ACCESS_KEY" }],
  ...patch,
});

describe("ProjectsPage", () => {
  it("shows the empty state when there are no projects (E1)", async () => {
    renderWithProviders(<ProjectsPage />);
    expect(await screen.findByText("Import your first project")).toBeInTheDocument();
    expect(screen.getAllByRole("link", { name: /Import/ })[0]).toHaveAttribute("href", "/import");
  });

  it("lists projects and deletes only after typing the name (AC-IMP-11)", async () => {
    let deleted: string | null = null;
    server.use(
      http.get(apiUrl("/api/v1/projects"), () => page(deleted ? [] : [project])),
      http.delete(apiUrl(`/api/v1/projects/${ID}`), ({ request }) => {
        deleted = new URL(request.url).searchParams.get("confirmName");
        return new HttpResponse(null, { status: 204 });
      }),
    );
    const { container } = renderWithProviders(<ProjectsPage />);
    const row = (await screen.findByRole("link", { name: "petshop" })).closest("tr") as HTMLElement;
    expect(within(row).getByText("Ready")).toBeInTheDocument();
    expect(within(row).getByText("java")).toBeInTheDocument();
    await expectNoA11yViolations(container);
    await userEvent.click(within(row).getByRole("button", { name: "Actions for petshop" }));
    await userEvent.click(await screen.findByRole("menuitem", { name: "Delete" }));
    const dialog = await screen.findByRole("alertdialog");
    const confirm = within(dialog).getByRole("button", { name: "Delete project" });
    expect(confirm).toBeDisabled();
    await userEvent.type(within(dialog).getByRole("textbox"), "petshop");
    await userEvent.click(confirm);
    await waitFor(() => expect(deleted).toBe("petshop"));
    expect(await screen.findByText("Import your first project")).toBeInTheDocument();
  });
});

describe("ProjectFiles", () => {
  function serve(files: Record<string, ReturnType<typeof content>>) {
    server.use(
      http.get(apiUrl(`/api/v1/projects/${ID}`), () =>
        HttpResponse.json({
          ...project,
          source: {
            url: null,
            ref: null,
            commitSha: null,
            archiveSha256: "a".repeat(64),
            originalFilename: "p.zip",
          },
          counts: {
            files: 3,
            sourceFiles: 1,
            ignored: 0,
            sensitive: 1,
            binary: 0,
            withDiagnostics: 0,
          },
          languages: [{ language: "java", files: 1, loc: 2 }],
          focusPaths: [],
          analyzedAt: null,
          indexedAt: null,
          analysisRecommended: false,
        }),
      ),
      http.post(
        apiUrl(`/api/v1/projects/${ID}/opened`),
        () => new HttpResponse(null, { status: 204 }),
      ),
      http.get(apiUrl(`/api/v1/projects/${ID}/files/tree`), ({ request }) => {
        const path = new URL(request.url).searchParams.get("path") ?? "";
        return HttpResponse.json(
          path === ""
            ? [
                node("src", "src", "DIR"),
                node("node_modules", "node_modules", "DIR", { ignored: "DEFAULT_RULE" }),
                node(".env", ".env", "FILE", { sensitive: "FILENAME:.env" }),
              ]
            : path === "src"
              ? [node("App.java", "src/App.java", "FILE")]
              : [],
        );
      }),
      http.get(apiUrl(`/api/v1/projects/${ID}/files/content`), ({ request }) => {
        const path = new URL(request.url).searchParams.get("path") ?? "";
        return HttpResponse.json(files[path]);
      }),
    );
  }

  it("browses with the keyboard and shows masked content", async () => {
    serve({ "src/App.java": content("src/App.java") });
    const { container } = renderWithProviders(<ProjectFiles projectId={ID} />);
    const tree = await screen.findByRole("tree", { name: "Project files" });
    const src = await within(tree).findByRole("treeitem", { name: "src" });
    expect(src).toHaveAttribute("tabindex", "0");
    expect(within(tree).getByRole("treeitem", { name: /node_modules/ })).toHaveTextContent(
      "ignored",
    );
    src.focus();
    await userEvent.keyboard("{ArrowRight}");
    const app = await within(tree).findByRole("treeitem", { name: "App.java" });
    await userEvent.keyboard("{ArrowDown}");
    expect(app).toHaveFocus();
    await userEvent.keyboard("{Enter}");
    expect(await screen.findByText("1 secret value masked")).toBeInTheDocument();
    expect(screen.getByLabelText("Content of src/App.java")).toHaveTextContent(
      "«masked:AWS_ACCESS_KEY»",
    );
    await userEvent.keyboard("{Home}");
    expect(src).toHaveFocus();
    await expectNoA11yViolations(container);
  });

  it("never shows sensitive content (AC-IMP-09)", async () => {
    serve({
      ".env": content(".env", {
        sensitive: true,
        sensitiveReason: "FILENAME:.env",
        content: null,
        maskedRanges: [],
      }),
    });
    renderWithProviders(<ProjectFiles projectId={ID} />);
    const tree = await screen.findByRole("tree");
    await userEvent.click(
      await within(tree).findByRole("treeitem", { name: /^\.env\s*sensitive$/ }),
    );
    expect(await screen.findByText("Sensitive: content hidden")).toBeInTheDocument();
    expect(screen.getByText(/FILENAME:.env/)).toBeInTheDocument();
  });

  it("explains a deleted project (E26)", async () => {
    server.use(
      http.get(apiUrl(`/api/v1/projects/${ID}`), () =>
        HttpResponse.json(
          { status: 404, code: "PROJECT_NOT_FOUND", detail: "This project doesn't exist anymore." },
          { status: 404 },
        ),
      ),
      http.post(
        apiUrl(`/api/v1/projects/${ID}/opened`),
        () => new HttpResponse(null, { status: 404 }),
      ),
    );
    renderWithProviders(<ProjectFiles projectId={ID} />);
    expect(await screen.findByText("This project doesn't exist anymore")).toBeInTheDocument();
  });
});
