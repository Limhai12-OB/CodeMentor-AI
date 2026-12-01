import { expect, test } from "@playwright/test";
import { expectAccessible, mockBackendUp } from "./fixtures";

/**
 * TESTING_STRATEGY §9.3 journeys not covered by a screen spec (P10-07), in a real browser against a
 * mocked API: J2 GitHub import, J10 Ollama down, J12 delete a project, J13 a long job survives
 * navigation.
 */

const P = "0190a000-0000-7000-8000-00000000a001";
const project = {
  id: P,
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
const page1 = (items: unknown[]) => ({
  items,
  page: 0,
  size: 100,
  totalItems: items.length,
  totalPages: 1,
});

test("J2: an invalid GitHub URL is rejected inline, then a valid one is checked and imported (AC-IMP-06/07)", async ({
  page,
}) => {
  await mockBackendUp(page);
  await page.route("**/api/v1/imports/github/resolve", (r) =>
    r.fulfill({
      json: {
        owner: "octo",
        repo: "hello",
        ref: "main",
        defaultBranch: "main",
        commitSha: "0123456789abcdef0123456789abcdef01234567",
        sizeKb: 2048,
        duplicates: [],
      },
    }),
  );
  let imported: unknown = null;
  await page.route("**/api/v1/imports/github", (r) => {
    imported = r.request().postDataJSON();
    return r.fulfill({
      status: 202,
      json: {
        project: { ...project, status: "IMPORTING", sourceType: "GITHUB" },
        job: { id: "job-2", type: "IMPORT_PIPELINE", status: "QUEUED" },
      },
    });
  });
  await page.route("**/api/v1/jobs/job-2", (r) =>
    r.fulfill({
      json: {
        id: "job-2",
        type: "IMPORT_PIPELINE",
        status: "RUNNING",
        projectId: P,
        stage: "EXTRACTING",
        progress: 0.1,
        counters: {},
        message: "Downloading…",
        error: null,
        resumable: false,
        createdAt: "2026-11-29T10:00:00Z",
        updatedAt: "2026-11-29T10:00:01Z",
        elapsedMs: 1000,
        etaMs: null,
        resultRef: null,
      },
    }),
  );
  await page.route("**/api/v1/jobs/job-2/events", (r) => r.fulfill({ status: 503 }));
  await page.goto("/import");
  await page.getByRole("tab", { name: /GitHub URL/ }).click();
  const url = page.getByLabel("Repository URL");
  await url.fill("http://github.com/octo/hello");
  await expect(page.getByText(/Use the form https:\/\/github.com/)).toBeVisible();
  await expect(page.getByRole("button", { name: "Check repository" })).toBeDisabled();
  await url.fill("https://github.com/octo/hello");
  await page.getByRole("button", { name: "Check repository" }).click();
  await expect(page.getByText("0123456")).toBeVisible();
  await page.getByRole("button", { name: "Import project" }).click();
  await expect(page).toHaveURL(/job=job-2/);
  expect(imported).toEqual({
    url: "https://github.com/octo/hello",
    commitSha: "0123456789abcdef0123456789abcdef01234567",
  });
  await expectAccessible(page);
});

test("J13: an import keeps showing its progress after navigating away and back (AC-X-02)", async ({
  page,
}) => {
  await mockBackendUp(page);
  await page.route("**/api/v1/jobs/job-1", (r) =>
    r.fulfill({
      json: {
        id: "job-1",
        type: "IMPORT_PIPELINE",
        status: "RUNNING",
        projectId: P,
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
      },
    }),
  );
  await page.route("**/api/v1/jobs/job-1/events", (r) => r.fulfill({ status: 503 }));
  const importUrl = `/import?job=job-1&project=${P}&name=petshop`;
  await page.goto(importUrl);
  await expect(page.getByText(/2 sensitive files detected/)).toBeVisible();
  await page.goto("/");
  await expect(page.getByRole("heading", { level: 1 })).toBeVisible();
  await page.goBack();
  await expect(page).toHaveURL(/job=job-1/);
  await expect(page.getByText(/2 sensitive files detected/)).toBeVisible();
});

test("J12: a project is deleted only after its name is typed (AC-IMP-11)", async ({ page }) => {
  await mockBackendUp(page);
  let deleted: string | null = null;
  await page.route("**/api/v1/projects?*", (r) =>
    r.fulfill({ json: page1(deleted ? [] : [project]) }),
  );
  await page.route(`**/api/v1/projects/${P}?*`, (r) => {
    if (r.request().method() !== "DELETE") return r.fallback();
    deleted = new URL(r.request().url()).searchParams.get("confirmName");
    return r.fulfill({ status: 204 });
  });
  await page.goto("/projects");
  await page.getByRole("button", { name: "Actions for petshop" }).click();
  await page.getByRole("menuitem", { name: "Delete" }).click();
  const dialog = page.getByRole("alertdialog");
  const confirm = dialog.getByRole("button", { name: "Delete project" });
  await expect(confirm).toBeDisabled();
  await expectAccessible(page);
  await dialog.getByRole("textbox").fill("petshop");
  await confirm.click();
  await expect(page.getByText("Import your first project")).toBeVisible();
  expect(deleted).toBe("petshop");
});

test("J10: with Ollama down the app says so and non-AI features keep working (AC-AI-02)", async ({
  page,
}) => {
  await mockBackendUp(page, {
    state: "UNAVAILABLE",
    ollamaReachable: false,
    ollamaVersion: null,
  } as never);
  await page.route("**/api/v1/projects?*", (r) => r.fulfill({ json: page1([project]) }));
  await page.goto("/");
  // The top bar and the AI card both say the AI is unavailable, with a way forward.
  await expect(page.getByRole("button", { name: /AI unavailable|Ollama/i }).first()).toBeVisible();
  await expect(page.getByText(/Ollama isn't running/).first()).toBeVisible();
  // Non-AI features keep working: the project list loads.
  await expect(page.getByRole("link", { name: "petshop" }).first()).toBeVisible();
  await expectAccessible(page);
});
