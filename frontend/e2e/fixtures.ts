import AxeBuilder from "@axe-core/playwright";
import { expect, type Page } from "@playwright/test";

/** Mirrors the backend contract (backend/openapi.json). Test data only. */
export const systemInfo = {
  version: "0.1.0-SNAPSHOT",
  dataDir: "/Users/test/.codementor/data",
  databaseUrlRedacted: "jdbc:postgresql://localhost:5432/codementor",
  postgresVersion: "17.12",
  pgvectorVersion: "0.8.7",
  javaVersion: "21.0.13",
  telemetry: false,
  networkDestinations: [],
};

export const aiStatus = {
  state: "READY",
  ollamaReachable: true,
  ollamaVersion: "0.40.11",
  baseUrl: "http://localhost:11434",
  isLoopback: true,
  missingModels: [],
  loadedModels: [],
  checkedAt: "2026-11-29T10:00:00Z",
};

const route = (taskType: string, label: string, model: string, fallbackModel: string | null) => ({
  taskType,
  label,
  model,
  fallbackModel,
  temperature: taskType === "EMBEDDING" ? null : 0.3,
  numCtx: taskType === "EMBEDDING" ? null : 8192,
  numPredict: taskType === "EMBEDDING" ? null : 1200,
  seed: null,
  think: null,
  embeddingDim: taskType === "EMBEDDING" ? 1024 : null,
  status: "OK",
});

export const routing = {
  version: 1,
  routes: [
    route("TUTOR_CHAT", "Tutor chat", "qwen3:4b", "llama3.2:3b"),
    route("EXPLANATION", "Explanations", "qwen3:4b", "llama3.2:3b"),
    route("ANSWER_EVALUATION", "Answer evaluation", "qwen2.5:7b", "qwen3:4b"),
    route("QUICK_TASK", "Quick tasks", "llama3.2:3b", "qwen3:4b"),
    route("EMBEDDING", "Embeddings", "bge-m3:latest", null),
  ],
};

const model = (name: string, sizeBytes: number, capabilities: string[], thinking: string) => ({
  name,
  digest: `sha256:${name}`,
  sizeBytes,
  family: name.split(":")[0],
  parameterSize: "4.0B",
  quantization: "Q4_K_M",
  capabilities,
  contextLength: 40960,
  embeddingDim: capabilities.includes("embedding") ? 1024 : null,
  thinking,
  assignedTo: [],
  estimatedResidentBytesAtDefaultCtx: sizeBytes + 1_600_000_000,
});

export const models = [
  model("qwen3:4b", 2_497_293_918, ["completion", "thinking"], "ALWAYS"),
  model("qwen2.5:7b", 4_683_087_332, ["completion"], "NONE"),
  model("llama3.2:3b", 2_019_393_189, ["completion"], "NONE"),
  model("bge-m3:latest", 1_157_672_605, ["embedding"], "NONE"),
];

export const runtime = {
  version: 1,
  memoryMode: "BALANCED",
  keepAlive: "5m",
  memoryCeilingBytes: 8_053_063_680,
  maxConcurrentGenerations: 1,
  thinkingAllowanceTokens: 1024,
  warmOnOpen: true,
  prefetchNextLesson: true,
  showThinking: false,
  coachNotesEnabled: false,
};

/** Backend up with a ready local AI. `status` overrides parts of the AI status. */
export async function mockBackendUp(page: Page, status: Partial<typeof aiStatus> = {}) {
  await page.route("**/api/v1/system/info", (route) => route.fulfill({ json: systemInfo }));
  await page.route("**/api/v1/ai/status", (r) => r.fulfill({ json: { ...aiStatus, ...status } }));
  await page.route("**/api/v1/ai/routing", (r) => r.fulfill({ json: routing }));
  await page.route("**/api/v1/ai/models", (r) => r.fulfill({ json: models }));
  await page.route("**/api/v1/ai/models/loaded", (r) => r.fulfill({ json: [] }));
  await page.route("**/api/v1/ai/runtime", (r) => r.fulfill({ json: runtime }));
  await page.route("**/api/v1/projects/*/progress/mastery", (r) =>
    r.fulfill({
      json: {
        concepts: [],
        thresholds: { strong: 0.8, needsReview: 0.5, minEvidence: 2 },
        disclaimer: "Estimated from your quiz answers. AI-evaluated answers can be wrong.",
      },
    }),
  );
  await page.route("**/api/v1/system/caches", (r) =>
    r.fulfill({
      json: {
        embeddingEntries: 12,
        embeddingBytes: 49_152,
        analysisEntries: 4,
        analysisBytes: 8_192,
      },
    }),
  );
  await page.route("**/api/v1/dashboard", (r) =>
    r.fulfill({
      json: { continueLearning: null, recommendations: [], progress: [], recentActivity: [] },
    }),
  );
  await page.route("**/api/v1/projects?*", (r) =>
    r.fulfill({ json: { items: [], page: 0, size: 100, totalItems: 0, totalPages: 0 } }),
  );
  await page.route("**/api/v1/ai/connection", (r) =>
    r.fulfill({
      json: {
        version: 1,
        baseUrl: status.baseUrl ?? aiStatus.baseUrl,
        isLoopback: status.isLoopback ?? true,
      },
    }),
  );
}

export async function mockBackendDown(page: Page) {
  await page.route("**/api/v1/**", (route) => route.abort("connectionrefused"));
}

/** Full WCAG 2.1 AA scan in a real browser, including colour contrast. */
export async function expectAccessible(page: Page) {
  // Next.js streams page metadata: wait for the <title> so axe doesn't scan a moment too early.
  await expect(page).toHaveTitle(/\S/);
  const results = await new AxeBuilder({ page })
    .withTags(["wcag2a", "wcag2aa", "wcag21a", "wcag21aa"])
    .analyze();
  expect(
    results.violations.map((v) => `${v.id}: ${v.nodes.map((n) => n.target.join(" ")).join(", ")}`),
  ).toEqual([]);
  // UX_SPECIFICATION §8 (P10-05): no horizontal page scrolling at 768 px and wider.
  const overflow = await page.evaluate(() => {
    const doc = document.documentElement;
    return {
      scroll: doc.scrollWidth,
      client: doc.clientWidth,
      scrollHeight: doc.scrollHeight,
      clientHeight: doc.clientHeight,
    };
  });
  if ((page.viewportSize()?.width ?? 0) >= 768)
    expect(overflow.scroll, "page scrolls horizontally").toBeLessThanOrEqual(overflow.client);
  // Only <main> scrolls; the document itself never does, or the sidebar and top bar scroll away
  // (e.g. absolutely positioned sr-only text escaping the scroll area).
  expect(overflow.scrollHeight, "the document scrolls vertically").toBeLessThanOrEqual(
    overflow.clientHeight,
  );
}
