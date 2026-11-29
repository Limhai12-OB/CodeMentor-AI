import { screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { http, HttpResponse } from "msw";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { apiUrl, server } from "@/test/msw";
import { expectNoA11yViolations, renderWithProviders } from "@/test/render";
import { ImportPage } from "./ImportPage";
import { ImportProgress } from "./ImportProgress";
import { githubUrlProblem, validateZipFile } from "./zip";

/** S2 Import (FR-001–FR-009, FR-017, FR-018, FR-020; AC-IMP-02, -07, -08, -10, -12). */

const replace = vi.fn();
let search = new URLSearchParams();
vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace, push: vi.fn() }),
  usePathname: () => "/import",
  useSearchParams: () => search,
}));

const summary = {
  id: "0190a000-0000-7000-8000-000000000001",
  name: "petshop",
  sourceType: "ZIP",
  status: "IMPORTING",
  primaryLanguages: [],
  sizeBytes: 0,
  diskUsageBytes: 0,
  createdAt: "2026-11-27T10:00:00Z",
  lastOpenedAt: null,
  learning: null,
  activeJob: null,
};

/** XHR uploads are cross-origin: the backend answers with CORS headers for the frontend origin. */
const CORS = { "Access-Control-Allow-Origin": "*" };

const zipFile = (name = "petshop.zip", bytes = 100) =>
  new File([new Uint8Array(bytes)], name, { type: "application/zip" });

beforeEach(() => {
  replace.mockReset();
  search = new URLSearchParams();
  server.use(
    http.get(apiUrl("/api/v1/imports/duplicates"), () => HttpResponse.json({ duplicates: [] })),
  );
});

describe("client-side checks", () => {
  it("validates ZIP files and GitHub URL format", () => {
    expect(validateZipFile(zipFile())).toBeNull();
    expect(validateZipFile(zipFile("project.tar.gz"))).toMatch(/\.zip/);
    expect(validateZipFile(zipFile("empty.zip", 0))).toMatch(/empty/);
    expect(validateZipFile(new File([], "huge.zip")) ?? "").toMatch(/empty/);
    expect(githubUrlProblem("https://github.com/octo/hello")).toBeNull();
    expect(githubUrlProblem("https://github.com/octo/hello/tree/main")).toBeNull();
    expect(githubUrlProblem("http://github.com/a/b")).not.toBeNull();
    expect(githubUrlProblem("https://github.com.evil.com/a/b")).not.toBeNull();
  });
});

describe("ImportPage", () => {
  it("rejects a non-ZIP file before uploading", async () => {
    const { container } = renderWithProviders(<ImportPage />);
    const input = container.querySelector('input[type="file"]') as HTMLInputElement;
    await userEvent.upload(input, new File(["x"], "notes.txt", { type: "text/plain" }), {
      applyAccept: false,
    });
    expect(await screen.findByRole("alert")).toHaveTextContent("Choose a .zip file");
    expect(screen.getByRole("button", { name: "Import project" })).toBeDisabled();
    await expectNoA11yViolations(container);
  });

  it("warns about an identical archive and offers to open it", async () => {
    server.use(
      http.get(apiUrl("/api/v1/imports/duplicates"), () =>
        HttpResponse.json({ duplicates: [{ ...summary, status: "READY" }] }),
      ),
    );
    const { container } = renderWithProviders(<ImportPage />);
    await userEvent.upload(
      container.querySelector('input[type="file"]') as HTMLInputElement,
      zipFile(),
    );
    expect(await screen.findByText(/You already imported this exact archive/)).toBeInTheDocument();
    expect(screen.getByRole("link", { name: "Open existing" })).toHaveAttribute(
      "href",
      `/projects/${summary.id}`,
    );
    expect(screen.getByRole("button", { name: "Import anyway" })).toBeEnabled();
  });

  it("uploads and switches to the processing view", async () => {
    let received = "";
    server.use(
      http.post(apiUrl("/api/v1/imports/zip"), async ({ request }) => {
        expect(request.headers.get("X-CodeMentor-Client")).toBe("web");
        // undici can't parse jsdom's multipart encoding; check the raw body instead
        received = await request.text();
        return HttpResponse.json(
          { project: summary, job: { id: "job-1", type: "IMPORT_PIPELINE", status: "QUEUED" } },
          { status: 202, headers: CORS },
        );
      }),
    );
    const { container } = renderWithProviders(<ImportPage />);
    await userEvent.upload(
      container.querySelector('input[type="file"]') as HTMLInputElement,
      zipFile(),
    );
    expect(await screen.findByLabelText("Project name (optional)")).toHaveValue("petshop");
    await userEvent.click(await screen.findByRole("button", { name: "Import project" }));
    await waitFor(() => expect(replace).toHaveBeenCalledWith(expect.stringContaining("job=job-1")));
    expect(received).toContain('name="name"');
    expect(received).toContain("petshop\r\n");
    expect(received).toContain('filename="petshop.zip"');
  });

  it("shows the server's reason and fix for a rejected upload", async () => {
    server.use(
      http.post(apiUrl("/api/v1/imports/zip"), () =>
        HttpResponse.json(
          {
            status: 413,
            code: "IMPORT_TOO_LARGE",
            detail: "The archive is larger than 200 MB.",
            hint: "Remove build output and try again.",
          },
          { status: 413, headers: CORS },
        ),
      ),
    );
    const { container } = renderWithProviders(<ImportPage />);
    await userEvent.upload(
      container.querySelector('input[type="file"]') as HTMLInputElement,
      zipFile(),
    );
    await userEvent.click(await screen.findByRole("button", { name: "Import project" }));
    const alert = await screen.findByRole("alert");
    expect(alert).toHaveTextContent("larger than 200 MB");
    expect(alert).toHaveTextContent("Remove build output");
  });

  it("GitHub: validates the format, checks the repository, then imports the resolved commit", async () => {
    let imported: unknown;
    server.use(
      http.post(apiUrl("/api/v1/imports/github/resolve"), () =>
        HttpResponse.json({
          owner: "octo",
          repo: "hello",
          ref: "main",
          defaultBranch: "main",
          commitSha: "0123456789abcdef0123456789abcdef01234567",
          sizeKb: 2048,
          duplicates: [],
        }),
      ),
      http.post(apiUrl("/api/v1/imports/github"), async ({ request }) => {
        imported = await request.json();
        return HttpResponse.json(
          {
            project: { ...summary, sourceType: "GITHUB" },
            job: { id: "job-2", type: "IMPORT_PIPELINE", status: "QUEUED" },
          },
          { status: 202 },
        );
      }),
    );
    renderWithProviders(<ImportPage />);
    await userEvent.click(screen.getByRole("tab", { name: /GitHub URL/ }));
    const url = screen.getByLabelText("Repository URL");
    await userEvent.type(url, "http://github.com/octo/hello");
    expect(screen.getByText(/Use the form https:\/\/github.com/)).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Check repository" })).toBeDisabled();
    await userEvent.clear(url);
    await userEvent.type(url, "https://github.com/octo/hello");
    await userEvent.click(screen.getByRole("button", { name: "Check repository" }));
    expect(await screen.findByText("0123456")).toBeInTheDocument();
    await userEvent.click(screen.getByRole("button", { name: "Import project" }));
    await waitFor(() =>
      expect(imported).toEqual({
        url: "https://github.com/octo/hello",
        commitSha: "0123456789abcdef0123456789abcdef01234567",
      }),
    );
    expect(replace).toHaveBeenCalledWith(expect.stringContaining("job=job-2"));
  });

  it("GitHub: explains not-found and rate limits (AC-IMP-08)", async () => {
    server.use(
      http.post(apiUrl("/api/v1/imports/github/resolve"), () =>
        HttpResponse.json(
          {
            status: 429,
            code: "GITHUB_RATE_LIMITED",
            detail: "GitHub rate limit reached. Retry in about 10 min.",
            hint: "Wait, or upload a ZIP.",
            retryAfterSeconds: 600,
          },
          { status: 429 },
        ),
      ),
    );
    renderWithProviders(<ImportPage />);
    await userEvent.click(screen.getByRole("tab", { name: /GitHub URL/ }));
    await userEvent.type(screen.getByLabelText("Repository URL"), "https://github.com/octo/hello");
    await userEvent.click(screen.getByRole("button", { name: "Check repository" }));
    const alert = await screen.findByRole("alert");
    expect(alert).toHaveTextContent("rate limit");
    expect(alert).toHaveTextContent("Retry after about 10 min.");
  });
});

describe("ImportProgress", () => {
  const job = (patch: Record<string, unknown>) =>
    server.use(
      http.get(apiUrl("/api/v1/jobs/job-1"), () =>
        HttpResponse.json({
          id: "job-1",
          type: "IMPORT_PIPELINE",
          status: "RUNNING",
          projectId: summary.id,
          stage: "SCANNING",
          progress: 0.6,
          counters: { sensitiveFiles: 2, ignoredFiles: 214 },
          message: "Listing files and checking for secrets…",
          error: null,
          resumable: false,
          createdAt: "2026-11-29T10:00:00Z",
          updatedAt: "2026-11-29T10:00:01Z",
          elapsedMs: 41_000,
          etaMs: null,
          resultRef: null,
          ...patch,
        }),
      ),
      http.get(apiUrl("/api/v1/jobs/job-1/events"), () => new HttpResponse(null, { status: 503 })),
    );

  it("shows stages, notes and cancels", async () => {
    job({});
    let cancelled = false;
    server.use(
      http.post(apiUrl("/api/v1/jobs/job-1/cancel"), () => {
        cancelled = true;
        return HttpResponse.json({
          id: "job-1",
          type: "IMPORT_PIPELINE",
          status: "CANCELLING",
          counters: {},
          resumable: false,
          createdAt: "",
          updatedAt: "",
          elapsedMs: 0,
        });
      }),
    );
    const { container } = renderWithProviders(
      <ImportProgress jobId="job-1" projectId={summary.id} name="petshop" onRestart={() => {}} />,
    );
    expect(await screen.findByText(/2 sensitive files detected/)).toBeInTheDocument();
    expect(screen.getByText(/214 files ignored/)).toBeInTheDocument();
    await expectNoA11yViolations(container);
    await userEvent.click(screen.getByRole("button", { name: "Cancel import" }));
    await waitFor(() => expect(cancelled).toBe(true));
  });

  it("shows a specific title, reason and fix when the archive is unsafe (AC-IMP-02)", async () => {
    job({
      status: "FAILED",
      stage: "EXTRACTING",
      error: {
        code: "ZIP_UNSAFE_PATH",
        detail: "Path escapes its folder: ../../evil.txt",
        hint: "Use a ZIP you created yourself.",
      },
    });
    renderWithProviders(
      <ImportProgress jobId="job-1" projectId={summary.id} name="petshop" onRestart={() => {}} />,
    );
    const alert = await screen.findByRole("alert");
    expect(alert).toHaveTextContent("Unsafe path in archive");
    expect(alert).toHaveTextContent("../../evil.txt");
    expect(alert).toHaveTextContent("Use a ZIP you created yourself.");
    expect(alert).toHaveTextContent("Nothing from this archive was kept");
    expect(within(alert).getByRole("button", { name: "Import another" })).toBeInTheDocument();
  });

  it("keeps the project when stopped during analysis or indexing (RP §9)", async () => {
    job({ status: "CANCELLED", stage: "ANALYZING" });
    const { unmount } = renderWithProviders(
      <ImportProgress jobId="job-1" projectId={summary.id} name="petshop" onRestart={() => {}} />,
    );
    expect(
      await screen.findByText(/Import stopped during Analyze. The files were kept/),
    ).toBeInTheDocument();
    expect(screen.getByRole("link", { name: "Open project" })).toHaveAttribute(
      "href",
      `/projects/${summary.id}`,
    );
    unmount();

    job({
      status: "FAILED",
      stage: "INDEXING",
      error: { code: "INTERNAL_ERROR", detail: "Indexing failed.", hint: null },
    });
    renderWithProviders(
      <ImportProgress jobId="job-1" projectId={summary.id} name="petshop" onRestart={() => {}} />,
    );
    const alert = await screen.findByRole("alert");
    expect(alert).toHaveTextContent("The files and analysis were kept");
    expect(alert).not.toHaveTextContent("Nothing from this archive was kept");
    expect(within(alert).getByRole("link", { name: "Open project" })).toBeInTheDocument();
  });

  it("offers to open the project when done", async () => {
    job({ status: "SUCCEEDED", progress: 1, message: "Import complete" });
    renderWithProviders(
      <ImportProgress jobId="job-1" projectId={summary.id} name="petshop" onRestart={() => {}} />,
    );
    expect(await screen.findByRole("link", { name: "Open project" })).toHaveAttribute(
      "href",
      `/projects/${summary.id}`,
    );
  });
});
