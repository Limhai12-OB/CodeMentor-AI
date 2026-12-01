import { http, HttpResponse } from "msw";
import { setupServer } from "msw/node";
import { API_ORIGIN } from "@/lib/api/client";
import type {
  AiStatus,
  ConnectionSettings,
  LoadedModel,
  ModelInfo,
  RoutingSettings,
  RuntimeSettings,
} from "@/features/ai/api";
import type { SystemInfo } from "@/features/system/useSystemInfo";

/** Test fixture matching the backend contract (backend/openapi.json). Tests only. */
export const systemInfoFixture: SystemInfo = {
  version: "0.1.0-SNAPSHOT",
  dataDir: "/Users/test/.codementor/data",
  databaseUrlRedacted: "jdbc:postgresql://localhost:5432/codementor",
  postgresVersion: "17.12 (Debian 17.12-1.pgdg12+1)",
  pgvectorVersion: "0.8.7",
  javaVersion: "21.0.13",
  telemetry: false,
  networkDestinations: [],
};

export const apiUrl = (path: string) => `${API_ORIGIN}${path}`;

/* AI fixtures: shapes from backend/openapi.json, values from the development machine's Ollama. */

export const aiStatusFixture: AiStatus = {
  state: "READY",
  ollamaReachable: true,
  ollamaVersion: "0.40.11",
  baseUrl: "http://localhost:11434",
  isLoopback: true,
  missingModels: [],
  loadedModels: [],
  checkedAt: "2026-11-29T10:00:00Z",
};

const route = (
  taskType: RoutingSettings["routes"][number]["taskType"],
  label: string,
  model: string,
  fallbackModel: string | null,
  extra: Partial<RoutingSettings["routes"][number]> = {},
): RoutingSettings["routes"][number] => ({
  taskType,
  label,
  model,
  fallbackModel,
  temperature: 0.3,
  numCtx: 8192,
  numPredict: 1200,
  seed: null,
  think: null,
  embeddingDim: null,
  status: "OK",
  ...extra,
});

export const routingFixture: RoutingSettings = {
  version: 3,
  routes: [
    route("TUTOR_CHAT", "Tutor chat", "qwen3:4b", "llama3.2:3b"),
    route("EXPLANATION", "Explanations", "qwen3:4b", "llama3.2:3b"),
    route("ANSWER_EVALUATION", "Answer evaluation", "qwen2.5:7b", "qwen3:4b"),
    route("QUICK_TASK", "Quick tasks", "llama3.2:3b", "qwen3:4b"),
    route("EMBEDDING", "Embeddings", "bge-m3:latest", null, {
      temperature: null,
      numCtx: null,
      numPredict: null,
      embeddingDim: 1024,
    }),
  ],
};

const model = (
  name: string,
  sizeBytes: number,
  capabilities: string[],
  thinking: ModelInfo["thinking"],
  extra: Partial<ModelInfo> = {},
): ModelInfo => ({
  name,
  digest: `sha256:${name}`,
  sizeBytes,
  family: name.split(":")[0],
  parameterSize: "4.0B",
  quantization: "Q4_K_M",
  capabilities,
  contextLength: 40960,
  embeddingDim: null,
  thinking,
  assignedTo: [],
  estimatedResidentBytesAtDefaultCtx: sizeBytes + 1_600_000_000,
  ...extra,
});

export const modelsFixture: ModelInfo[] = [
  model("qwen3:4b", 2_497_293_918, ["completion", "tools", "thinking"], "ALWAYS", {
    assignedTo: ["TUTOR_CHAT", "EXPLANATION"],
  }),
  model("qwen2.5:7b", 4_683_087_332, ["completion", "tools"], "NONE", {
    assignedTo: ["ANSWER_EVALUATION"],
  }),
  model("llama3.2:3b", 2_019_393_189, ["completion", "tools"], "NONE"),
  model("bge-m3:latest", 1_157_672_605, ["embedding"], "NONE", {
    embeddingDim: 1024,
    contextLength: 8192,
    assignedTo: ["EMBEDDING"],
  }),
];

export const connectionFixture: ConnectionSettings = {
  version: 1,
  baseUrl: "http://localhost:11434",
  isLoopback: true,
};

export const runtimeFixture: RuntimeSettings = {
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

export const loadedFixture: LoadedModel[] = [];

export const handlers = [
  http.get(apiUrl("/api/v1/system/info"), () => HttpResponse.json(systemInfoFixture)),
  http.get(apiUrl("/api/v1/ai/status"), () => HttpResponse.json(aiStatusFixture)),
  http.get(apiUrl("/api/v1/ai/routing"), () => HttpResponse.json(routingFixture)),
  http.get(apiUrl("/api/v1/ai/models"), () => HttpResponse.json(modelsFixture)),
  http.get(apiUrl("/api/v1/ai/models/loaded"), () => HttpResponse.json(loadedFixture)),
  http.get(apiUrl("/api/v1/ai/connection"), () => HttpResponse.json(connectionFixture)),
  http.get(apiUrl("/api/v1/ai/runtime"), () => HttpResponse.json(runtimeFixture)),
  // CORS preflight (XHR uploads with custom headers), answered like the backend does for the frontend origin.
  http.options(
    apiUrl("/api/v1/*"),
    ({ request }) =>
      new HttpResponse(null, {
        status: 204,
        headers: {
          "Access-Control-Allow-Origin": request.headers.get("Origin") ?? "*",
          "Access-Control-Allow-Methods": "GET,POST,PUT,PATCH,DELETE",
          "Access-Control-Allow-Headers": "X-CodeMentor-Client,X-Correlation-Id,Content-Type",
        },
      }),
  ),
  http.get(apiUrl("/api/v1/projects"), () =>
    HttpResponse.json({ items: [], page: 0, size: 100, totalItems: 0, totalPages: 0 }),
  ),
  http.get(apiUrl("/api/v1/projects/:projectId/progress/mastery"), () =>
    HttpResponse.json({
      concepts: [],
      thresholds: { strong: 0.8, needsReview: 0.5, minEvidence: 2 },
      disclaimer: "Estimated from your quiz answers. AI-evaluated answers can be wrong.",
    }),
  ),
  http.get(apiUrl("/api/v1/system/caches"), () =>
    HttpResponse.json({
      embeddingEntries: 0,
      embeddingBytes: 0,
      analysisEntries: 0,
      analysisBytes: 0,
    }),
  ),
  http.get(apiUrl("/api/v1/dashboard"), () =>
    HttpResponse.json({
      continueLearning: null,
      recommendations: [],
      progress: [],
      recentActivity: [],
    }),
  ),
];

/** A Problem Details response as the backend sends it. */
export const problem = (status: number, code: string, detail: string, hint?: string) =>
  HttpResponse.json(
    { status, code, detail, hint, correlationId: "test-correlation", retryable: status >= 500 },
    { status },
  );

export const server = setupServer(...handlers);

/** Simulates the backend being down (fetch rejects). */
export const backendDown = http.get(apiUrl("/api/v1/system/info"), () => HttpResponse.error());
