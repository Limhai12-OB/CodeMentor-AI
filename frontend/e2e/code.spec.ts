import { expect, test, type Page } from "@playwright/test";
import { expectAccessible, mockBackendUp } from "./fixtures";

/**
 * S5 Code Deep Dive and S5b Tutor in a real browser (mocked API): Monaco renders locally (no
 * external requests), Explain streams with citation chips, accessibility at all viewports.
 */

const ID = "0190a000-0000-7000-8000-0000000000dd";
const F = "0190a000-0000-7000-8000-0000000000f1";
const SERVICE = "src/PetService.java";
const SOURCE = [
  "package com.acme;",
  "",
  "@Service",
  "public class PetService {",
  "  private final PetRepository pets;",
  "",
  "  public Pet addPet(Long ownerId, Pet pet) {",
  "    return pets.save(pet);",
  "  }",
  "}",
].join("\n");

const node = (name: string, path: string, kind: "DIR" | "FILE") => ({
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
  flags: {
    ignored: null,
    sensitive: null,
    binary: false,
    parseStatus: "PARSED",
    hasDiagnostics: false,
  },
});

async function mockProject(page: Page) {
  await mockBackendUp(page);
  await page.route(`**/api/v1/projects/${ID}`, (r) =>
    r.fulfill({
      json: {
        id: ID,
        name: "petshop",
        sourceType: "ZIP",
        status: "READY",
        source: {
          archiveSha256: null,
          commitSha: null,
          originalFilename: "p.zip",
          ref: null,
          url: null,
        },
        sizeBytes: 1,
        diskUsageBytes: 1,
        createdAt: "2026-11-29T10:00:00Z",
        lastOpenedAt: null,
        analyzedAt: null,
        analysisRecommended: false,
        languages: [],
        counts: {
          files: 1,
          sourceFiles: 1,
          ignored: 0,
          sensitive: 0,
          binary: 0,
          withDiagnostics: 0,
        },
        focusPaths: [],
        activeJob: null,
      },
    }),
  );
  await page.route(`**/api/v1/projects/${ID}/opened`, (r) => r.fulfill({ status: 204 }));
  await page.route(`**/api/v1/projects/${ID}/learner-profile`, (r) =>
    r.fulfill({
      json: {
        level: "INTERMEDIATE",
        familiarity: [],
        goal: null,
        focusPaths: [],
        detectedTechnologies: [],
      },
    }),
  );
  await page.route(`**/api/v1/projects/${ID}/files/tree*`, (r) => {
    const path = new URL(r.request().url()).searchParams.get("path") ?? "";
    return r.fulfill({
      json:
        path === ""
          ? [
              node("src", "src", "DIR"),
              {
                ...node(".env", ".env", "FILE"),
                flags: { ...node(".env", ".env", "FILE").flags, sensitive: "FILENAME:.env" },
              },
            ]
          : [node("PetService.java", SERVICE, "FILE")],
    });
  });
  await page.route(`**/api/v1/projects/${ID}/files/content*`, (r) =>
    new URL(r.request().url()).searchParams.get("path") === ".env"
      ? r.fulfill({
          json: {
            fileId: "0190a000-0000-7000-8000-0000000000e0",
            path: ".env",
            language: null,
            sizeBytes: 20,
            lineCount: 1,
            sha256: null,
            binary: false,
            tooLarge: false,
            sensitive: true,
            sensitiveReason: "FILENAME:.env",
            content: null,
            maskedRanges: [],
          },
        })
      : r.fulfill({
          json: {
            fileId: F,
            path: SERVICE,
            language: "java",
            sizeBytes: SOURCE.length,
            lineCount: 10,
            sha256: null,
            binary: false,
            tooLarge: false,
            sensitive: false,
            sensitiveReason: null,
            content: SOURCE,
            maskedRanges: [],
          },
        }),
  );
  await page.route(`**/api/v1/projects/${ID}/files/outline*`, (r) =>
    r.fulfill({
      json: [
        {
          id: "s-class",
          fileId: F,
          path: SERVICE,
          kind: "CLASS",
          name: "PetService",
          qualifiedName: "com.acme.PetService",
          signature: null,
          startLine: 3,
          endLine: 10,
          roles: [],
          synthetic: false,
          children: [
            {
              id: "s-add",
              fileId: F,
              path: SERVICE,
              kind: "METHOD",
              name: "addPet",
              qualifiedName: "com.acme.PetService#addPet(Long, Pet)",
              signature: "public Pet addPet(Long ownerId, Pet pet)",
              startLine: 7,
              endLine: 9,
              roles: [],
              synthetic: false,
              children: [],
            },
          ],
        },
      ],
    }),
  );
  await page.route(`**/api/v1/projects/${ID}/learning-paths/active/topics/lookup*`, (r) =>
    r.fulfill({ json: [] }),
  );
  await page.route(`**/api/v1/projects/${ID}/chat/messages*`, (r) =>
    r.request().method() === "GET"
      ? r.fulfill({ json: { items: [], nextCursor: null } })
      : r.fallback(),
  );
}

function sse(events: [string, unknown][]): string {
  return events.map(([e, d]) => `event: ${e}\ndata: ${JSON.stringify(d)}\n\n`).join("");
}

test("explains a method in the real editor with citation chips and no external requests", async ({
  page,
}) => {
  const external: string[] = [];
  page.on("request", (r) => {
    const host = new URL(r.url()).hostname;
    if (
      !["127.0.0.1", "localhost"].includes(host) &&
      !r.url().startsWith("data:") &&
      !r.url().startsWith("blob:")
    )
      external.push(r.url());
  });
  await mockProject(page);
  await page.route(`**/api/v1/projects/${ID}/explanations`, (r) =>
    r.fulfill({
      headers: { "Content-Type": "text/event-stream" },
      body: sse([
        [
          "meta",
          {
            generationId: "g1",
            model: "gemma3:4b",
            fallbackUsed: false,
            taskType: "EXPLANATION",
            evidence: [
              {
                id: "E1",
                fileId: F,
                path: SERVICE,
                startLine: 7,
                endLine: 9,
                symbol: "addPet",
                retrievedVia: "target",
              },
            ],
            relatedCode: [],
            limitedEvidence: false,
            cached: false,
          },
        ],
        ["delta", { text: `## Purpose\nSaves a new pet {{cite:${F}:7-9}}.\n` }],
        [
          "done",
          {
            id: "x1",
            markdown: `## Purpose\nSaves a new pet {{cite:${F}:7-9}}.\n`,
            citations: [{ marker: "m", fileId: F, path: SERVICE, startLine: 7, endLine: 9 }],
            outcome: "OK",
          },
        ],
      ]),
    }),
  );
  await page.goto(`/projects/${ID}/code?path=${encodeURIComponent(SERVICE)}&symbol=s-add`);
  // Monaco is bundled and tokenises Java.
  await expect(page.locator(".monaco-editor .view-lines")).toContainText(
    "public class PetService",
    { timeout: 20_000 },
  );
  const deepDive = page.getByRole("complementary", { name: "Deep Dive" });
  const isWide = (page.viewportSize()?.width ?? 0) >= 1024;
  if (!isWide) await page.getByRole("tab", { name: "Explain" }).click();
  await expect(deepDive.getByText("addPet").first()).toBeVisible();
  await deepDive.getByRole("button", { name: /^Explain/ }).click();
  await expect(
    deepDive.getByRole("button", { name: new RegExp(`, source: ${SERVICE} lines 7 to 9$`) }),
  ).toBeVisible();
  await expectAccessible(page);
  expect(external).toEqual([]);
});

test("the tutor page is accessible and answers with sources", async ({ page }) => {
  await mockProject(page);
  const stored: unknown[] = [];
  const answer = `Pets are saved in addPet {{cite:${F}:7-9}}.`;
  const evidence = [
    {
      id: "E1",
      fileId: F,
      path: SERVICE,
      startLine: 7,
      endLine: 9,
      symbol: null,
      retrievedVia: "search",
    },
  ];
  await page.route(`**/api/v1/projects/${ID}/chat/messages*`, (r) => {
    if (r.request().method() === "POST") {
      // Like the backend: the question and the answer are stored, newest first.
      stored.unshift({
        id: "u1",
        role: "USER",
        content: "Where are pets saved?",
        citations: [],
        evidence: [],
        limitedEvidence: false,
        model: null,
        outcome: null,
        createdAt: "2026-11-30T10:00:00Z",
      });
      stored.unshift({
        id: "a1",
        role: "ASSISTANT",
        content: answer,
        citations: [{ marker: "m", fileId: F, path: SERVICE, startLine: 7, endLine: 9 }],
        evidence,
        limitedEvidence: false,
        model: "qwen3:4b",
        outcome: "OK",
        createdAt: "2026-11-30T10:00:01Z",
      });
    }
    return r.request().method() === "POST"
      ? r.fulfill({
          headers: { "Content-Type": "text/event-stream" },
          body: sse([
            [
              "meta",
              {
                generationId: "g2",
                model: "qwen3:4b",
                fallbackUsed: false,
                taskType: "TUTOR_CHAT",
                evidence: [
                  {
                    id: "E1",
                    fileId: F,
                    path: SERVICE,
                    startLine: 7,
                    endLine: 9,
                    symbol: null,
                    retrievedVia: "search",
                  },
                ],
                relatedCode: [],
                limitedEvidence: false,
                cached: false,
              },
            ],
            ["delta", { text: `Pets are saved in addPet {{cite:${F}:7-9}}.` }],
            [
              "done",
              {
                id: "c1",
                markdown: `Pets are saved in addPet {{cite:${F}:7-9}}.`,
                citations: [],
                outcome: "OK",
              },
            ],
          ]),
        })
      : r.fulfill({ json: { items: stored, nextCursor: null } });
  });
  await page.goto(`/projects/${ID}/tutor`);
  await page.getByRole("textbox", { name: "Ask the tutor" }).fill("Where are pets saved?");
  await page.getByRole("button", { name: "Send" }).click();
  await expect(
    page.getByRole("button", { name: new RegExp(`, source: ${SERVICE} lines 7 to 9$`) }),
  ).toBeVisible();
  await expectAccessible(page);
});

test("the editor context menu offers the learning actions", async ({ page }) => {
  test.skip((page.viewportSize()?.width ?? 0) < 1024, "three-pane layout only");
  await mockProject(page);
  const errors: string[] = [];
  page.on("console", (m) => {
    if (m.type() === "error") errors.push("console: " + m.text().slice(0, 4000));
  });
  page.on("pageerror", (e) => errors.push("pageerror: " + e.message.slice(0, 4000)));
  await page.goto(`/projects/${ID}/code?path=${encodeURIComponent(SERVICE)}`);
  // The actions resolve the symbol from the outline, so wait for it.
  await expect(page.getByRole("region", { name: "Outline" })).toBeVisible();
  // "✦ Explain" code lenses above the declarations.
  await expect(
    page.locator(".monaco-editor .codelens-decoration", { hasText: "Explain addPet" }),
  ).toBeVisible();
  const line = page.locator(".monaco-editor .view-line", { hasText: "public Pet addPet" });
  await expect(line).toBeVisible({ timeout: 20_000 });
  await line.click({ button: "right" });
  const item = page.getByRole("menuitem", { name: "Explain this symbol" });
  await expect(item).toBeVisible();
  await expect(page.getByRole("menuitem", { name: "Find references in search" })).toBeVisible();
  // Monaco ignores a mouse-up right after the menu opens (no accidental picks): pause like a person.
  await page.waitForTimeout(500);
  await item.click();
  await expect(page).toHaveURL(/symbol=s-add/);
  await expect(
    page.getByRole("complementary", { name: "Deep Dive" }).getByText("addPet").first(),
  ).toBeVisible();
});

test("journey 5: a sensitive file is hidden and can't be explained (AC-IMP-09, AC-DD-05)", async ({
  page,
}) => {
  await mockProject(page);
  await page.goto(`/projects/${ID}/code`);
  if ((page.viewportSize()?.width ?? 0) < 1024)
    await page.getByRole("tab", { name: "Files" }).click();
  await expect(page.getByRole("tree", { name: "Project files" })).toBeVisible();
  await page.getByRole("treeitem", { name: /\.env/ }).click();
  await expect(page.getByText("Content hidden")).toBeVisible();
  await expect(page.locator(".monaco-editor")).toHaveCount(0);
  if ((page.viewportSize()?.width ?? 0) < 1024)
    await page.getByRole("tab", { name: "Explain" }).click();
  const deepDive = page.getByRole("complementary", { name: "Deep Dive" });
  await expect(deepDive.getByRole("note")).toContainText("may contain secrets");
  await expect(deepDive.getByRole("button", { name: /^Explain/ })).toHaveCount(0);
  await expectAccessible(page);
});

test("journey 10: with Ollama down, Explain says why and the explorer and Info still work (AC-AI-02)", async ({
  page,
}) => {
  await mockProject(page);
  await mockBackendUp(page, { state: "UNAVAILABLE", ollamaReachable: false });
  await page.route(`**/api/v1/projects/${ID}/symbols/s-add`, (r) =>
    r.fulfill({
      json: {
        id: "s-add",
        fileId: F,
        path: SERVICE,
        kind: "METHOD",
        name: "addPet",
        qualifiedName: "com.acme.PetService#addPet(Long, Pet)",
        signature: "public Pet addPet(Long ownerId, Pet pet)",
        startLine: 7,
        endLine: 9,
        annotations: [],
        modifiers: ["public"],
        roles: [],
        routes: [],
        doc: null,
        loc: 3,
        complexity: 1,
        parent: null,
        relationCounts: {},
      },
    }),
  );
  await page.route(`**/api/v1/projects/${ID}/symbols/s-add/relations*`, (r) =>
    r.fulfill({ json: [] }),
  );
  await page.goto(`/projects/${ID}/code?path=${encodeURIComponent(SERVICE)}&symbol=s-add`);
  await expect(page.locator(".monaco-editor .view-lines")).toContainText(
    "public class PetService",
    { timeout: 20_000 },
  );
  if ((page.viewportSize()?.width ?? 0) < 1024)
    await page.getByRole("tab", { name: "Explain" }).click();
  const deepDive = page.getByRole("complementary", { name: "Deep Dive" });
  await expect(deepDive.getByRole("note")).toContainText("Ollama isn't running");
  await deepDive.getByRole("tab", { name: "Info" }).click();
  await expect(deepDive.getByText("public Pet addPet(Long ownerId, Pet pet)")).toBeVisible();
  await expectAccessible(page);
});
