# CodeMentor AI — API Contracts

Version 1.0 · 2026-11-29 · **Authoritative REST/SSE contract.** Supersedes `docs/architecture/API_SPECIFICATION.md`. Backed by [DATABASE_DESIGN.md](../database/DATABASE_DESIGN.md). Behaviour per the [PRD](../product/PRD.md), [architecture](../architecture/SYSTEM_ARCHITECTURE.md) and [AI engine](../ai/AI_PIPELINE.md).

During implementation, springdoc generates OpenAPI 3.1 (`/api/v1/openapi.json`, snapshot `backend/openapi.json`). The snapshot must match this document. Differences are fixed in both in the same change.

---

## 1. Endpoint index

| Area | Brief item | Method & path | Sync/Async |
|---|---|---|---|
| **Projects** | Create + Import (ZIP) | `POST /imports/zip` | 202 job |
| | Create + Import (GitHub) | `POST /imports/github` | 202 job |
| | Import preflight | `POST /imports/github/resolve`, `GET /imports/duplicates` | sync |
| | List | `GET /projects` | sync |
| | Retrieve | `GET /projects/{projectId}` | sync |
| | Update metadata | `PATCH /projects/{projectId}` | sync |
| | Record opened | `POST /projects/{projectId}/opened` | sync |
| | Delete | `DELETE /projects/{projectId}?confirmName=` | sync |
| **Project analysis** | Trigger analysis | `POST /projects/{projectId}/analysis` | 202 job |
| | Retrieve status | `GET /projects/{projectId}/analysis/status` | sync |
| | Retrieve overview | `GET /projects/{projectId}/overview` | sync |
| | Technologies | `GET /projects/{projectId}/technologies` | sync |
| | Structure, modules, entry points, routes, dependencies, complexity | `GET /projects/{projectId}/{structure\|modules\|entry-points\|routes\|dependencies\|complexity}` | sync |
| | Overview narrative | `POST/GET /projects/{projectId}/overview/narrative` | SSE / sync |
| **Files** | Tree | `GET /projects/{projectId}/files/tree` | sync |
| | Content | `GET /projects/{projectId}/files/content` | sync |
| | Metadata | `GET /projects/{projectId}/files/metadata` | sync |
| | Path index (palette) | `GET /projects/{projectId}/files/index` | sync |
| **Code intelligence** | Symbols (outline / search) | `GET /projects/{projectId}/files/outline`, `GET /projects/{projectId}/symbols` | sync |
| | Symbol detail | `GET /projects/{projectId}/symbols/{symbolId}` | sync |
| | Relationships | `GET /projects/{projectId}/symbols/{symbolId}/relations` | sync |
| | Related symbols | `GET /projects/{projectId}/symbols/{symbolId}/related` | sync |
| | Go to definition | `GET /projects/{projectId}/definition` | sync |
| | Search code | `POST /projects/{projectId}/search` | sync |
| | Explain code | `POST /projects/{projectId}/explanations` | SSE |
| | Concept quick-explain | `POST /projects/{projectId}/concepts/explain` | sync |
| | Tutor chat | `GET/POST/DELETE /projects/{projectId}/chat/messages` | sync / SSE |
| | Cancel generation | `POST /generations/{generationId}/cancel` | sync |
| **Learning** | Learner profile | `GET/PUT /projects/{projectId}/learner-profile` | sync |
| | Generate path | `POST /projects/{projectId}/learning-paths` | 202 job |
| | Retrieve path(s) | `GET /projects/{projectId}/learning-paths`, `GET …/learning-paths/active`, `GET /learning-paths/{pathId}` | sync |
| | Modules | `GET /learning-paths/{pathId}/modules`, `GET /modules/{moduleId}` | sync |
| | Topics | `GET /learning-paths/{pathId}/topics`, `GET /topics/{topicId}` | sync |
| | Lessons | `GET /projects/{projectId}/lessons`, `GET /lessons/recent`, `GET /topics/{topicId}/lesson` | sync |
| | Generate lesson | `POST /topics/{topicId}/lesson` | SSE |
| | Lesson events | `POST /topics/{topicId}/lesson/viewed`, `POST /topics/{topicId}/lesson/complete` | sync |
| | Mark topic progress | `PUT /topics/{topicId}/progress` | sync |
| **Practice** | Generate quiz | `POST /topics/{topicId}/quizzes`, `POST /projects/{projectId}/quizzes/weak-areas` | 202 job |
| | List quizzes | `GET /topics/{topicId}/quizzes` | sync |
| | Retrieve questions | `GET /quizzes/{quizId}` | sync |
| | Start attempt | `POST /quizzes/{quizId}/attempts` | sync |
| | Save answer | `PUT /attempts/{attemptId}/answers/{questionId}` | sync |
| | Reveal hint | `POST /attempts/{attemptId}/questions/{questionId}/hint` | sync |
| | Submit answers | `POST /attempts/{attemptId}/submit` | 200 or 202 job |
| | Evaluate answers | `POST /attempts/{attemptId}/evaluate` | 202 job |
| | Dispute | `POST /attempts/{attemptId}/answers/{questionId}/dispute`, `DELETE …/dispute` | sync |
| | Retrieve attempts | `GET /attempts/{attemptId}`, `GET /projects/{projectId}/attempts`, `GET /quizzes/{quizId}/attempts` | sync |
| **Progress** | Retrieve progress | `GET /projects/{projectId}/progress` | sync |
| | Topic mastery indicators | `GET /projects/{projectId}/progress/mastery` | sync |
| | Learning history | `GET /projects/{projectId}/progress/history` | sync |
| | Sessions | `GET /projects/{projectId}/progress/sessions` | sync |
| | Recommendations | `GET /projects/{projectId}/recommendations` | sync |
| | Reset | `POST /projects/{projectId}/progress/reset` | sync |
| | Dashboard | `GET /dashboard` | sync |
| **AI settings** | Ollama status | `GET /ai/status` | sync |
| | Discover models | `GET /ai/models`, `POST /ai/models/refresh` | sync |
| | Loaded models / unload | `GET /ai/models/loaded`, `POST /ai/models/{model}/unload` | sync |
| | Configure endpoint | `GET/PUT /ai/connection` | sync |
| | Test connection | `POST /ai/connection/test` | sync |
| | Model routing / select models | `GET /ai/routing`, `PUT /ai/routing`, `PUT /ai/routing/{taskType}` | sync |
| | Runtime / resources | `GET/PUT /ai/runtime` | sync |
| | Health check | `POST /ai/health-check` | sync |
| | Aggregate + reset | `GET /ai/settings`, `POST /ai/settings/reset` | sync |
| **Jobs** | Status / stream / cancel / resume | `GET /jobs`, `GET /jobs/{jobId}`, `GET /jobs/{jobId}/events`, `GET /jobs/{jobId}/log`, `POST /jobs/{jobId}/cancel`, `POST /jobs/{jobId}/resume` | sync / SSE |
| **System** | Info / errors | `GET /system/info`, `GET /system/errors` | sync |

"Create" and "Import" are one operation by design: a project always has a source (PRD FR-001–008, FR-020). There's no empty-project creation.

---

## 2. API standards

### 2.1 Base, versioning, formats
| Aspect | Standard |
|---|---|
| Base URL | `http://127.0.0.1:8080/api/v1` |
| Versioning | Major version in the URI (`/api/v1`). Additive changes (new fields, endpoints, enum values documented as extensible) don't bump it. Breaking changes → `/api/v2` alongside v1 until the frontend migrates (single repo, so in practice one release) |
| Request format | `application/json; charset=utf-8`. Uploads: `multipart/form-data` |
| Response format | `application/json`. Streams: `text/event-stream`. Errors: `application/problem+json` |
| Naming | Paths kebab-case plural nouns. JSON camelCase. Enums UPPER_SNAKE |
| IDs / time | UUID strings. ISO-8601 UTC timestamps |
| Nulls | Absent optional fields are omitted in requests. Responses include documented nullable fields as `null` |
| Unknown fields | Rejected in requests (400). Clients must ignore unknown response fields (forward compatibility) |

### 2.2 Headers
| Header | Direction | Rule |
|---|---|---|
| `X-CodeMentor-Client: web` | request | **Required on all non-GET requests** (CSRF defence, SECURITY_ARCHITECTURE §8). Missing → 403 `CSRF_HEADER_MISSING` |
| `X-Correlation-Id` | both | Optional on request (≤ 64 chars `[A-Za-z0-9-]`). Echoed or generated. Included in every error |
| `Idempotency-Key` | request | Optional on job-creating POSTs (§2.7) |
| `If-None-Match` / `ETag` | both | File content and AI settings (§2.8) |
| `If-Match` | request | Optional optimistic concurrency on settings updates (§2.8) |
| `Location` | response | On 201/202 |
| `Retry-After` | response | On 429/503 when known |

### 2.3 Status codes
| Code | Use |
|---|---|
| 200 | Successful read or synchronous action with a body |
| 201 | Resource created synchronously (`Location`) |
| 202 | Async job accepted. Body `JobRef` (+ resource refs). `Location: /api/v1/jobs/{id}` |
| 204 | Success without body |
| 304 | ETag match |
| 400 | Malformed request or field validation (`VALIDATION_FAILED`, `PATH_INVALID`) |
| 403 | Header/host/origin protections |
| 404 | Unknown resource (`*_NOT_FOUND`) |
| 409 | State conflict (`PROJECT_NOT_READY`, `CONFIRMATION_REQUIRED`, `JOB_ALREADY_RUNNING`, …) |
| 412 | `If-Match` precondition failed (`SETTINGS_VERSION_CONFLICT`) |
| 413 / 415 | Upload too large / not a ZIP |
| 422 | Semantically invalid (`GITHUB_URL_INVALID`, `MODEL_NOT_INSTALLED`, `IDEMPOTENCY_KEY_REUSED`, `OLLAMA_URL_INVALID`) |
| 429 | `GENERATION_BUSY`, `GITHUB_RATE_LIMITED` |
| 500 | `INTERNAL_ERROR` |
| 502 / 504 | Upstream (GitHub/Ollama) error / timeout outside streams |
| 503 | `AI_UNAVAILABLE`, `AI_BUSY` |

### 2.4 Error format (RFC 9457)
```json
{
  "type": "https://codementor.local/problems/project-not-ready",
  "title": "Project not ready",
  "status": 409,
  "detail": "Analysis is still running for this project.",
  "instance": "/api/v1/projects/0193…/learning-paths",
  "code": "PROJECT_NOT_READY",
  "correlationId": "c0ffee-1234",
  "retryable": true,
  "hint": "Wait for analysis to finish, then try again.",
  "errors": [ { "field": "url", "code": "PATTERN", "message": "Must be https://github.com/{owner}/{repo}" } ]
}
```
`code` values are stable (catalogue §11). `detail`/`hint` are user-safe. Never stack traces, file contents, or secret values.

### 2.5 Validation
- Bean Validation on request records. Constraint messages map to `errors[]` with `field`, `code` (`REQUIRED`, `SIZE`, `PATTERN`, `MIN`, `MAX`, `ENUM`, `FORMAT`), and `message`.
- Common limits: project name 1–120 · search query 1–500 · chat message 1–4 000 · free-text answer ≤ 4 000 · goal ≤ 300 · dispute reason ≤ 500 · range explanations ≤ 400 lines · page size ≤ 100 (search ≤ 50) · JSON body ≤ 256 KB.
- **File paths** (`path` query param): ≤ 1 024 chars, relative, normalised server-side, no `..`/NUL/leading `/`. Must exist in the project inventory (PathGuard). Violations → 400 `PATH_INVALID`. Unknown → 404 `FILE_NOT_FOUND`.
- Domain rules (READY state, confirmations, ownership of IDs by the project in the path) → 409/404 with specific codes. A child resource ID that doesn't belong to the path's project → 404 (no cross-project access).

### 2.6 Pagination & sorting
**Offset pages** (stable, bounded lists):
```
GET /projects?page=0&size=20&sort=lastOpenedAt,desc
```
```ts
interface Page<T> { items: T[]; page: number; size: number; totalItems: number; totalPages: number }
```
`size` default 20, max 100. `sort` from a per-endpoint allow-list (`field,asc|desc`). Unknown sort fields → 400.

**Cursor pages** (append-only timelines: history, chat, job log, sessions):
```
GET /projects/{id}/progress/history?limit=50&cursor=…
```
```ts
interface CursorPage<T> { items: T[]; nextCursor: string | null }
```
Opaque base64url cursor of `(createdAt, id)`. `limit` default 50, max 200. Order newest first.

### 2.7 Idempotency
| Endpoint class | Behaviour |
|---|---|
| GET, PUT, DELETE | Idempotent by definition (PUTs are full replacements or set-to-value, e.g. topic progress) |
| Job-creating POSTs (`/imports/*`, `/analysis`, `/learning-paths`, `/quizzes`, `/evaluate`) | Optional `Idempotency-Key` (≤ 100 chars). Stored in `idempotency_key` for 10 min with a request hash. Same key + same request → original response replayed (same `JobRef`). Same key + different request → 422 `IDEMPOTENCY_KEY_REUSED` |
| Natural idempotency | Starting analysis while one runs → 409 `JOB_ALREADY_RUNNING` with the running `JobRef`. Generating a quiz/path while one runs for the same topic/project → 409 with the running job |
| `POST /attempts/{id}/submit` | Idempotent by state: a second submit → 409 `ATTEMPT_ALREADY_SUBMITTED` with the current result |
| Lesson-viewed / opened | Idempotent effects (upsert/no-op if already in progress) |

### 2.8 Caching & concurrency
- `GET /files/content` returns `ETag: "<sha256>"`. `If-None-Match` → 304.
- AI settings resources carry `version` (integer) and `ETag: "<version>"`. `PUT` with `If-Match` → 412 on mismatch. Without `If-Match` → last-write-wins (single user).
- API responses with file content: `Cache-Control: no-store`.

### 2.9 Async processing
```mermaid
sequenceDiagram
    participant C as Client
    participant A as API
    participant J as Job runner
    C->>A: POST /projects/{id}/analysis (Idempotency-Key)
    A-->>C: 202 { job: { id, status: QUEUED } }, Location: /api/v1/jobs/{id}
    C->>A: GET /jobs/{id}/events (SSE)
    J-->>A: stage/progress updates
    A-->>C: event: progress { stage, progress, counters }
    A-->>C: event: completed { resultRef }
    Note over C: fallback: poll GET /jobs/{id} every 2 s
    C->>A: POST /jobs/{id}/cancel
    A-->>C: 202 { status: CANCELLING }
```
- **Job resource** (`JobView`) is the single status contract for long work: `status`, `stage`, `progress` (0–1 or null), `counters`, `elapsedMs`, `etaMs`, `error` (Problem Details), `resumable`, `resultRef`.
- **SSE job events:** `progress`, `stage`, `warning`, `completed`, `failed`, `cancelled`, plus a heartbeat comment every 15 s. `GET` with no custom header needed (read-only).
- **Streaming generations** (explanations, chat, lessons, narrative) are **not jobs**: request-scoped SSE with `generationId`, cancellable via `POST /generations/{id}/cancel` or by disconnecting (§6.3).
- **Project processing status** is also summarised by `GET /projects/{id}/analysis/status` for screens that don't track a specific job.

---

## 3. Projects

### 3.1 Types
```ts
type ProjectStatus = "IMPORTING" | "ANALYZING" | "INDEXING" | "READY" | "PARTIAL" | "FAILED";
type SourceType = "ZIP" | "GITHUB";

interface ProjectSummary {
  id: string; name: string; sourceType: SourceType; status: ProjectStatus;
  primaryLanguages: string[]; sizeBytes: number; diskUsageBytes: number;
  createdAt: string; lastOpenedAt: string | null;
  learning: { completedTopics: number; totalTopics: number } | null;
  activeJob: JobRef | null;
}
interface ProjectDetail extends ProjectSummary {
  source: { url: string | null; ref: string | null; commitSha: string | null; archiveSha256: string; originalFilename: string | null };
  counts: { files: number; sourceFiles: number; ignored: number; sensitive: number; binary: number; withDiagnostics: number };
  languages: { language: string; files: number; loc: number }[];
  focusPaths: string[];
  analyzedAt: string | null; indexedAt: string | null;
}
interface ImportStarted { project: ProjectSummary; job: JobRef }
```

### 3.2 Endpoints
**`POST /imports/zip`** (multipart: `file` (required, `.zip`), `name?` (1–120), `focusPaths?` (repeated)) → **202** `ImportStarted`. Errors: 413 `IMPORT_TOO_LARGE`, 415 `ZIP_INVALID`, 400. Archive-content errors (`ZIP_UNSAFE_PATH`, `ZIP_TOO_MANY_ENTRIES`, `ZIP_BOMB_SUSPECTED`) arrive via the job (`failed` event) because they're detected while streaming.

**`POST /imports/github/resolve`**
```ts
// request
{ url: string }
// 200
{ owner: string; repo: string; ref: string; defaultBranch: string; commitSha: string; sizeKb: number | null;
  duplicates: ProjectSummary[] }
```
Errors: 422 `GITHUB_URL_INVALID` (no network call made), 404 `GITHUB_NOT_FOUND`, 429 `GITHUB_RATE_LIMITED` (`Retry-After`), 502 `GITHUB_UNAVAILABLE`.

**`POST /imports/github`**: `{ url: string; commitSha?: string; name?: string; focusPaths?: string[] }` → **202** `ImportStarted`. Supports `Idempotency-Key`.

**Implementation notes (P3):**
- `ProjectDetail` is returned flat (all `ProjectSummary` fields plus details), matching `extends`.
- `source.archiveSha256` is `null` for a GitHub project until its archive has been downloaded.
- Failed jobs include `error.hint` (the suggested fix, FR-018).
- `GITHUB_RATE_LIMITED` carries `retryAfterSeconds` in the Problem body; there's no `Retry-After` header yet.
- `Idempotency-Key` on `POST /imports/github` isn't implemented yet.
- `TreeNode` also has `children` (filled when `depth > 1`) and `truncated`.
- Files `metadata` returns the pre-analysis subset: `module`, `symbolsCount`, `imports`, `importedBy`, `taughtIn` and `indexState` arrive with Phase 4/5.

**`GET /imports/duplicates?archiveSha256=`** or **`?githubUrl=&commitSha=`** → `{ duplicates: ProjectSummary[] }` (FR-020. The client computes SHA-256 before upload).

**`GET /projects?page&size&sort&status`**: sort ∈ `lastOpenedAt, name, createdAt` → `Page<ProjectSummary>`.

**`GET /projects/{projectId}`** → `ProjectDetail` (side-effect free).

**`PATCH /projects/{projectId}`**: `{ name?: string; focusPaths?: string[] }` → `ProjectDetail`. Changing `focusPaths` returns the project with `analysisRecommended: true` (analysis isn't auto-triggered).

**`POST /projects/{projectId}/opened`** → 204 (updates `last_opened_at`).

**`DELETE /projects/{projectId}?confirmName={name}`** → 204. Mismatch → 409 `CONFIRMATION_REQUIRED`. A running job is cancelled first. Workspace and orphaned cache rows are purged after commit.

---

## 4. Project analysis

**`POST /projects/{projectId}/analysis`**
```ts
interface TriggerAnalysisRequest {
  mode: "INCREMENTAL" | "FULL";              // INCREMENTAL reuses content-addressed caches (DATABASE_DESIGN §4.12, §5.5)
  scope: "ANALYSIS_AND_INDEX" | "INDEX_ONLY"; // INDEX_ONLY = re-embed (e.g. embedding model change)
}
```
→ **202** `{ job: JobRef }`. 409 `JOB_ALREADY_RUNNING` (body includes the running job). Supports `Idempotency-Key`.

**`GET /projects/{projectId}/analysis/status`**
```ts
interface AnalysisStatus {
  projectStatus: ProjectStatus;
  activeJob: JobView | null;
  analysis: { state: "NOT_STARTED" | "RUNNING" | "DONE" | "FAILED"; analyzedAt: string | null; analyzerVersion: string | null;
              files: { parsed: number; partial: number; failed: number; timeout: number; skipped: number } };
  index: IndexStatus;
  diagnostics: { errors: number; warnings: number; byCode: { code: string; count: number }[] };
}
interface IndexStatus {
  state: "NOT_STARTED" | "BUILDING" | "READY" | "STALE" | "FAILED";
  versionId: string | null; embeddingModel: string | null; embeddingDim: number | null;
  chunksTotal: number; chunksEmbedded: number; semanticAvailable: boolean; semanticCoverage: number;
  indexedFiles: number; ignoredFiles: number; sensitiveFiles: number; lastIndexedAt: string | null;
}
```

**`GET /projects/{projectId}/overview`** → `OverviewView { project, technologies, languages, structure, modules, entryPoints, routesCount, learning, status: AnalysisStatus, complexity | null }` (one call for the Overview screen).

**Implemented (P4-24):** `OverviewView` = `{ technologies, structure, modules, entryPoints, routesCount, routes (first 12), keyComponents, status, complexity }`. The project itself comes from `GET /projects/{id}` (cached by the client) and `learning` is added with learning paths (Phase 5). `StructureEntry` lists the children of the root below a single wrapper folder, collapsing single-child chains. `GET …/modules/{moduleId}/files` → `ModuleFile[]` (404 `RESOURCE_NOT_FOUND` for a module of another project). Route items are `ProjectRoute`, with `handler: SymbolSummary | null`.

**`GET /projects/{projectId}/technologies`** → `TechnologyView[]`
```ts
interface TechnologyView { name: string; category: "LANGUAGE"|"FRAMEWORK"|"BUILD"|"DATA"|"TESTING"|"TOOLING"|"RUNTIME";
  version: string | null; confidence: "HIGH" | "MEDIUM";
  evidence: { fileId: string; path: string; line: number | null; detail: string | null }[] }
```
Other read endpoints: `GET …/structure` (top-level dirs with role/count/languages) · `GET …/modules` (`ModuleGraphView {nodes, edges}`) · `GET …/modules/{moduleId}/files` · `GET …/entry-points` · `GET …/routes` · `GET …/dependencies` (external) · `GET …/complexity` (S) · `GET …/diagnostics?stage=&severity=&page=` (`Page<Diagnostic>`).

**Narrative:** `POST /projects/{projectId}/overview/narrative` (SSE §6.3, `{ regenerate?: boolean }`) · `GET …/overview/narrative` → `GeneratedText` or 404 `NARRATIVE_NOT_GENERATED`.

---

## 5. Files

**`GET /projects/{projectId}/files/tree?path=&depth=1`**: children of `path` (`''` = root), dirs first → `TreeNode[]`
```ts
interface TreeNode { id: string; name: string; path: string; kind: "DIR" | "FILE"; childCount: number | null;
  language: string | null; role: string | null; sizeBytes: number;
  flags: { ignored: string | null; sensitive: string | null; binary: boolean; parseStatus: string; hasDiagnostics: boolean } }
```
`depth` ≤ 3. Large directories are truncated at 5 000 children with `truncated: true` on the parent (paginate via `?offset=`).

**`GET /projects/{projectId}/files/content?path=`** → `FileContent` (+ `ETag`)
```ts
interface FileContent {
  fileId: string; path: string; language: string | null; lineCount: number; sizeBytes: number; sha256: string;
  sensitive: boolean; sensitiveReason: string | null;  // sensitive → content null (FR-015)
  binary: boolean; tooLarge: boolean;                  // → content null
  content: string | null;                              // masked spans replaced with «masked:RULE»
  maskedRanges: { line: number; startCol: number; endCol: number; rule: string }[];
}
```

**`GET /projects/{projectId}/files/metadata?path=`** → `FileMetadata`
```ts
interface FileMetadata {
  fileId: string; path: string; kind: "FILE" | "DIR"; language: string | null; role: string | null;
  sizeBytes: number; lineCount: number | null; loc: number | null; sha256: string | null; encoding: string | null;
  ignored: string | null; sensitive: string | null; binary: boolean;
  parseStatus: "PENDING"|"PARSED"|"PARTIAL"|"FAILED"|"TIMEOUT"|"SKIPPED"|"NOT_APPLICABLE";
  module: { id: string; key: string; layer: string } | null;
  symbolsCount: number; imports: { specifier: string; resolution: "RESOLVED"|"EXTERNAL"|"UNRESOLVED"; targetPath: string | null }[];
  importedBy: { fileId: string; path: string }[];
  diagnostics: { severity: string; code: string; message: string; line: number | null }[];
  taughtIn: { topicId: string; title: string }[];      // topics anchored to this file (active path)
  indexState: "PENDING" | "CHUNKED" | "EMBEDDED" | "SKIPPED" | "FAILED" | null;
}
```

**`GET /projects/{projectId}/files/index`** → `{ paths: string[]; truncated: boolean }` (≤ 50 000. Excludes nothing, since flags are shown in the palette via the tree).

---

## 6. Code intelligence

### 6.1 Symbols & relationships
```ts
type SymbolKind = "PACKAGE"|"CLASS"|"INTERFACE"|"ENUM"|"RECORD"|"ANNOTATION_TYPE"|"METHOD"|"CONSTRUCTOR"|"FIELD"
  |"ENUM_CONSTANT"|"FUNCTION"|"TYPE_ALIAS"|"COMPONENT"|"VARIABLE"|"MODULE";
type Confidence = "EXACT" | "NAME_MATCH" | "AMBIGUOUS" | "UNRESOLVED";
interface SymbolSummary { id: string; kind: SymbolKind; name: string; qualifiedName: string; signature: string | null;
  fileId: string; path: string; startLine: number; endLine: number; roles: string[]; synthetic: boolean }
interface SymbolNode extends SymbolSummary { children: SymbolNode[] }
interface Relation {
  id: string;
  kind: "EXTENDS"|"IMPLEMENTS"|"CALLS"|"INJECTS"|"INSTANTIATES"|"RENDERS"|"USES_HOOK"|"MAPS_ENTITY"|"REPOSITORY_FOR"|"PROVIDES_BEAN"|"HAS_FIELD_OF_TYPE"|"RETURNS"|"ANNOTATED_WITH";
  direction: "OUTGOING" | "INCOMING";
  confidence: Confidence;
  target: { symbol: SymbolSummary } | { external: string } | { candidates: SymbolSummary[] } | { unresolved: string };
  sourceLine: number | null;
}
interface SymbolDetail extends SymbolSummary {
  annotations: { name: string; values: Record<string, unknown> }[]; modifiers: string[]; doc: string | null;
  parent: SymbolSummary | null; routes: RouteView[]; relationCounts: Record<string, number>;
}
```
| Endpoint | Query params | Response |
|---|---|---|
| `GET /projects/{id}/files/outline?path=` | — | `SymbolNode[]` |
| `GET /projects/{id}/symbols` | `q` (prefix/contains on name), `kind`, `role`, `path`, `page`, `size`, `sort=name` | `Page<SymbolSummary>` |
| `GET /projects/{id}/symbols/{symbolId}` | — | `SymbolDetail` |
| `GET /projects/{id}/symbols/{symbolId}/relations` | `direction=OUTGOING\|INCOMING\|BOTH` (default BOTH), `kind` (multi), `minConfidence=EXACT\|NAME_MATCH\|AMBIGUOUS\|UNRESOLVED` (default UNRESOLVED = all) | `Relation[]` |
| `GET /projects/{id}/symbols/{symbolId}/related` | `limit` (≤ 20) | `RelatedSymbol[]` |
| `GET /projects/{id}/definition` | `path`, `line`, `column` | `Location` or 404 `DEFINITION_NOT_FOUND` |

```ts
// Related symbols: structural neighbours first (graph), then semantically similar symbols (vector), each with a reason
interface RelatedSymbol { symbol: SymbolSummary; score: number;
  reason: { kind: "STRUCTURAL"; relation: Relation["kind"]; confidence: Confidence } | { kind: "SIMILAR_CODE"; similarity: number } }
interface Location { fileId: string; path: string; startLine: number; endLine: number; symbolId: string | null }
```

### 6.2 Search
**`POST /projects/{projectId}/search`**
```ts
interface SearchRequest {
  query: string;                                    // 1..500
  mode?: "HYBRID" | "KEYWORD" | "SEMANTIC";         // default HYBRID
  filters?: { languages?: string[]; pathPrefix?: string; roles?: string[]; symbolKinds?: SymbolKind[] };
  page?: number; size?: number;                     // size ≤ 50
}
interface SearchResult { chunkId: string; fileId: string; path: string; startLine: number; endLine: number;
  symbol: { id: string; name: string; kind: SymbolKind } | null; language: string;
  snippet: string; highlights: { line: number; startCol: number; endCol: number }[];
  score: number; matchType: "KEYWORD" | "SEMANTIC" | "BOTH" | "SYMBOL" }
interface SearchResponse extends Page<SearchResult> {
  effectiveMode: "HYBRID" | "KEYWORD" | "SEMANTIC" | "KEYWORD_ONLY"; semanticCoverage: number }
```
409 `PROJECT_NOT_READY` before analysis completes. Semantic mode with no embeddings → `effectiveMode: "KEYWORD_ONLY"` (not an error).

### 6.3 Explanations (streamed)
**`POST /projects/{projectId}/explanations`** (`Accept: text/event-stream`)
```ts
interface ExplanationRequest {
  target: { type: "FILE"; path: string }
        | { type: "SYMBOL"; symbolId: string }
        | { type: "RANGE"; path: string; startLine: number; endLine: number }   // ≤ 400 lines
        | { type: "CONCEPT"; concept: string; moduleId?: string };               // architectural concept
  depth: "BEGINNER" | "INTERMEDIATE" | "ADVANCED";
  regenerate?: boolean;
}
```
Pre-stream errors (normal HTTP + Problem Details): 404, 409 `FILE_SENSITIVE`, 409 `PROJECT_NOT_READY`, 503 `AI_UNAVAILABLE`, 429 `GENERATION_BUSY`.

**SSE event protocol (all streaming endpoints):**
| Event | Data |
|---|---|
| `meta` | `{ generationId, model, fallbackUsed, taskType, evidence: EvidenceRef[], relatedCode: Relation[], limitedEvidence, cached }` |
| `queue` | `{ position, reason: "WAITING_FOR_MODEL" \| "LOADING_MODEL" }` |
| `loading` | `{ model }`. Sent right after `meta` when the model isn't in Ollama's memory yet, so the first token waits for a cold load (S10 E7, implemented in P10-06). Not sent when Ollama's process list can't be read |
| `thinking` | `{ text }` (only if `showThinking` is enabled) or `{ active: true }` (progress signal) |
| `delta` | `{ text }`. Citations already canonical (`{{cite:fileId:start-end}}`) |
| `done` | `{ id, markdown, citations: Citation[], stats: { inputTokens, outputTokens, thinkingTokens, totalMs }, outcome: "OK" \| "STOPPED" \| "INCOMPLETE" }` |
| `error` | Problem Details |
| `: hb` | Heartbeat comment every 15 s |

```ts
interface EvidenceRef { id: string; fileId: string; path: string; startLine: number; endLine: number; symbol: string | null; retrievedVia: string }
interface Citation { marker: string; fileId: string; path: string; startLine: number; endLine: number }
interface GeneratedText { id: string; markdown: string; citations: Citation[]; evidence: EvidenceRef[]; relatedCode: Relation[];
  limitedEvidence: boolean; model: string; fallbackUsed: boolean; stopped: boolean; stale: boolean; createdAt: string }
```
`GET /projects/{projectId}/explanations/{explanationId}` → `GeneratedText`.

> **Implemented (Phase 6):**
> - **Errors before vs. during the stream:** model and AI errors (`AI_UNAVAILABLE`, `GENERATION_BUSY`, `AI_ERROR`…) arrive as an `error` event after the stream opens, because the model is resolved when generation starts. Validation, `FILE_SENSITIVE`, `PROJECT_NOT_READY` and 404 still come back as normal HTTP errors before the stream.
> - **`meta`:** also carries `stale` (a cached answer whose content hash, model or prompt version no longer matches).
> - **Cache hit:** the stream is just `meta` (`cached: true`) followed by `done`, with no generation.
> - **`done.stats`:** contains `inputTokens`, `outputTokens`, `totalMs`, `firstContentMs` and `citationsRemoved`. `citationsRemoved` counts the invalid citations removed from the answer, which gives raw citation validity for AI_EVALUATION §3.
> - **`thinking`:** a progress signal `{active: true}`, sent at most once per second.
**`POST /generations/{generationId}/cancel`** → 202 (404 if already finished). A client disconnect also cancels.

### 6.4 Concepts & tutor
- `POST /projects/{id}/concepts/explain` `{ concept: string }` → `{ concept, markdown, citations, topicId: string | null }`.
- `GET /projects/{id}/chat/messages?limit&cursor` → `CursorPage<ChatMessage>`.
- `POST /projects/{id}/chat/messages` (SSE) `{ content: string; context?: { path?, startLine?, endLine?, symbolId?, topicId? } }`.
- `DELETE /projects/{id}/chat/messages?confirm=true` → 204.

---

## 7. Learning

### 7.1 Types
```ts
type Level = "BEGINNER" | "INTERMEDIATE" | "ADVANCED";
type TopicStatus = "NOT_STARTED" | "IN_PROGRESS" | "COMPLETED" | "SKIPPED";
interface LearnerProfile { level: Level; familiarity: { technology: string; rating: "NONE" | "BASIC" | "COMFORTABLE" }[];
  goal: string | null; focusPaths: string[]; detectedTechnologies: string[] /* read-only */ }
interface LearningPathSummary { id: string; status: "GENERATING" | "ACTIVE" | "ARCHIVED" | "FAILED"; goal: string | null;
  createdAt: string; activatedAt: string | null; archivedAt: string | null;
  moduleCount: number; topicCount: number; completedTopics: number; model: string }
interface ModuleView { id: string; pathId: string; position: number; title: string; summary: string | null;
  progress: { completed: number; total: number }; topics: TopicSummary[] }
interface TopicSummary { id: string; moduleId: string; position: number; title: string; difficulty: Level; estMinutes: number;
  optional: boolean; generalConcept: boolean; status: TopicStatus; prerequisitesMet: boolean; recommended: boolean }
interface TopicView extends TopicSummary {
  description: string | null; objectives: string[]; concepts: string[];
  prerequisites: TopicSummary[]; requiredBy: TopicSummary[];
  anchors: { fileId: string; path: string; startLine: number; endLine: number; symbol: string | null; note: string | null; valid: boolean }[];
  lesson: { exists: boolean; version: number | null; stale: boolean };
  practice: { quizzes: number; bestBand: string | null } }
interface LessonView extends GeneratedText { topicId: string; version: number; depth: Level;
  sections: { concept: string; whyItExists: string; implementation: string; walkthrough: string;
              analogy: string | null; commonMistakes: string | null; summary: string;
              knowledgeChecks: { question: string; answer: string }[] };
  references: { kind: "CITATION" | "EXCERPT" | "ANCHOR"; fileId: string; path: string; startLine: number; endLine: number; symbol: string | null }[] }
interface LessonListItem { topicId: string; topicTitle: string; moduleTitle: string; projectId: string; projectName: string;
  lessonStatus: "NONE" | "READY" | "GENERATING" | "FAILED"; topicStatus: TopicStatus; lastOpenedAt: string | null }
```

### 7.2 Endpoints
| Method & path | Request | Response / errors |
|---|---|---|
| `GET /projects/{id}/learner-profile` | — | `LearnerProfile` (defaults if none) |
| `PUT /projects/{id}/learner-profile` | `LearnerProfile` (minus read-only) | `LearnerProfile` (upsert) |
| `POST /projects/{id}/learning-paths` | `{ replaceActive?: boolean }` + `Idempotency-Key` | 202 `{ job, pathId }` · 409 `CONFIRMATION_REQUIRED` (active path exists and `replaceActive` ≠ true) · 409 `PROJECT_NOT_READY` · 409 `JOB_ALREADY_RUNNING` |
| `GET /projects/{id}/learning-paths?status=` | — | `LearningPathSummary[]` |
| `GET /projects/{id}/learning-paths/active` | — | `LearningPathSummary & { modules: ModuleView[] }` · 404 `PATH_NOT_FOUND` |
| `GET /learning-paths/{pathId}` | — | same shape (archived = read-only) |
| `GET /learning-paths/{pathId}/modules` | — | `ModuleView[]` |
| `GET /modules/{moduleId}` | — | `ModuleView` |
| `GET /learning-paths/{pathId}/topics` | `moduleId?`, `status?`, `difficulty?` | `TopicSummary[]` (path order) |
| `GET /topics/{topicId}` | — | `TopicView` |
| `GET /projects/{id}/lessons` | `status?` | `LessonListItem[]` |
| `GET /lessons/recent?limit=10` | — | `LessonListItem[]` (across projects, FR-157 [Proposal]) |
| `GET /topics/{topicId}/lesson` | — | `LessonView` · 404 `LESSON_NOT_GENERATED` |
| `POST /topics/{topicId}/lesson` (SSE) | `{ depth?: Level; regenerate?: boolean }` | Stream (§6.3). Previous READY version kept until success |
| `POST /topics/{topicId}/lesson/viewed` | — | 204 (status → IN_PROGRESS if NOT_STARTED. Learning event + session update) |
| `POST /topics/{topicId}/lesson/complete` | — | `TopicProgressView` |
| `PUT /topics/{topicId}/progress` | `{ status: TopicStatus }` | `TopicProgressView` (upsert, `source: MANUAL`) |

```ts
interface TopicProgressView { topicId: string; status: TopicStatus; source: "AUTO" | "MANUAL";
  firstOpenedAt: string | null; completedAt: string | null; updatedAt: string }
```

---

## 8. Practice

### 8.1 Types
```ts
type QuestionType = "MCQ" | "TRUE_FALSE" | "CODE_READING" | "EXPLANATION" | "SHORT_ANSWER" | "DEBUGGING";
interface QuizSummary { id: string; topicId: string | null; kind: "TOPIC" | "WEAK_AREAS"; status: "GENERATING" | "READY" | "FAILED";
  questionCount: number; types: QuestionType[]; createdAt: string; attempts: number; bestScore: number | null }
interface QuestionView {                       // never contains answers, rubric or explanation
  id: string; position: number; type: QuestionType; difficulty: Level; prompt: string;
  excerpt: { path: string; startLine: number; endLine: number; language: string; code: string;
             modified: { line: number; before: string; after: string; operator: string } | null } | null;
  options: string[] | null; hasHint: boolean; answerFormat: "CHOICE" | "BOOLEAN" | "TEXT" }
interface QuizView extends QuizSummary { questions: QuestionView[]; generatorModel: string; verifierModel: string | null }
interface AttemptView { id: string; quizId: string; status: "IN_PROGRESS" | "GRADING" | "GRADED" | "PARTIALLY_PENDING";
  startedAt: string; submittedAt: string | null;
  answers: { questionId: string; answered: boolean; hintUsed: boolean }[] }
interface AnswerInput { selectedIndex?: number; booleanAnswer?: boolean; text?: string }   // exactly one, matching answerFormat
interface AnswerResult {
  questionId: string; status: "GRADED" | "PENDING" | "UNANSWERED";
  score: 0 | 0.5 | 1 | null; correct: boolean | null; confidence: "HIGH" | "MEDIUM" | "LOW" | null;
  grader: "DETERMINISTIC" | string;            // model name for LLM grading
  yourAnswer: AnswerInput | null; hintUsed: boolean;
  expected: { correctIndex?: number; correctBoolean?: boolean; accepted?: string[]; modelAnswer?: string };
  criteria: { id: string; criterion: string; judgement: "MET" | "PARTIAL" | "NOT_MET"; reason: string }[] | null;
  feedback: { didWell: string; improve: string; keyIdea: string } | null;
  misconception: string | null; explanation: string; evidence: Citation[];
  disputed: boolean; disputeReason: string | null }
interface AttemptResult extends AttemptView { score: number | null; objective: { correct: number; total: number };
  aiEvaluated: number; results: AnswerResult[]; gradingJob: JobRef | null; topicCompleted: boolean }
```

### 8.2 Endpoints
| Method & path | Request | Response / errors |
|---|---|---|
| `POST /topics/{topicId}/quizzes` | `{ questionCount?: 3..10 (default 5); types?: QuestionType[] }` + `Idempotency-Key` | 202 `{ job, quizId }` · 409 `PROJECT_NOT_READY` · 503 `AI_UNAVAILABLE` |
| `POST /projects/{id}/quizzes/weak-areas` (S) | `{ questionCount? }` | 202 · 409 `NOT_ENOUGH_MASTERY_DATA` |
| `GET /topics/{topicId}/quizzes` | — | `QuizSummary[]` |
| `GET /quizzes/{quizId}` | — | `QuizView` · 409 `QUIZ_NOT_READY` while generating |
| `POST /quizzes/{quizId}/attempts` | — | 201 `AttemptView` (or 200 with the existing IN_PROGRESS attempt, which allows resuming) |
| `PUT /attempts/{attemptId}/answers/{questionId}` | `AnswerInput` | 200 `{ questionId, answered: true }` · 409 `ATTEMPT_ALREADY_SUBMITTED` · 400 format mismatch. **Upsert** (no duplicate rows) |
| `POST /attempts/{attemptId}/questions/{questionId}/hint` | — | `{ hint: string }` (records `hintUsed`) · 404 `HINT_NOT_AVAILABLE` |
| `POST /attempts/{attemptId}/submit` | `{ answers?: { questionId, …AnswerInput }[] }` (optional final batch) | **200** `AttemptResult` (all deterministic) · **202** `AttemptResult` with `gradingJob` (free-text answers) · 409 `ATTEMPT_ALREADY_SUBMITTED` |
| `POST /attempts/{attemptId}/evaluate` | `{ scope: "PENDING" \| "ALL_FREE_TEXT" }` + `Idempotency-Key` | 202 `{ job }`. Grades `PENDING` answers (FR-100) or re-evaluates free text. Re-evaluation adds an `answer_evaluation` row. The final grade follows ASSESSMENT_ENGINE §5 |
| `POST /attempts/{attemptId}/answers/{questionId}/dispute` | `{ reason?: string }` | `AnswerResult` (excluded from mastery) |
| `DELETE /attempts/{attemptId}/answers/{questionId}/dispute` | — | `AnswerResult` |
| `GET /attempts/{attemptId}` | — | `AttemptResult` (answers revealed only after submission) |
| `GET /quizzes/{quizId}/attempts` | — | `AttemptView[]` |
| `GET /projects/{id}/attempts` | `page, size, topicId?` | `Page<AttemptSummary>` (`{ id, quizId, topicTitle, submittedAt, score, objective, aiEvaluated, pending }`) |

---

## 9. Progress

| Method & path | Response |
|---|---|
| `GET /projects/{id}/progress` | `ProgressSummary` |
| `GET /projects/{id}/progress/mastery` | `MasteryView` |
| `GET /projects/{id}/progress/history?limit&cursor&type` | `CursorPage<HistoryEntry>` |
| `GET /projects/{id}/progress/sessions?limit&cursor` | `CursorPage<SessionView>` |
| `GET /projects/{id}/recommendations` | `Recommendation[]` (≤ 3) |
| `POST /projects/{id}/progress/reset` `{ confirmName }` | 204 · 409 `CONFIRMATION_REQUIRED` |
| `GET /dashboard` | `DashboardView` |

**Implemented in P9-05 (2026-12-01):**
- **`ProgressSummary`:** counts non-optional topics of the active path. `timeThisWeekSeconds` is the active time of sessions with activity in the last 7 days (a rolling week).
- **`MasteryView`:** recomputed from the graded answers on every read, so recency decay is current. It lists the active path's concepts in path order, then any other concept with evidence. `estimate` is rounded to one decimal.
- **History `type`:** must be one of the `HistoryEntry` types (`400 VALIDATION_FAILED` otherwise). Titles are rendered from the event metadata.
- **Reset:** a confirmation name other than the project name returns `409 CONFIRMATION_REQUIRED` with `details.expectedName`.

```ts
interface ProgressSummary { pathId: string | null;
  overall: { completed: number; total: number; percent: number };   // countable topics only (UX §6)
  modules: { moduleId: string; title: string; completed: number; total: number }[];
  quizzesTaken: number; lastActivityAt: string | null;
  timeThisWeekSeconds: number }                                      // from sessions; informational
interface MasteryView {
  concepts: { key: string; label: string;
              band: "NOT_ENOUGH_DATA" | "NEEDS_REVIEW" | "DEVELOPING" | "STRONG";
              estimate: number | null;           // approximate; UI shows only in details, labelled "estimate"
              evidenceCount: number; aiEvaluatedCount: number; disputedExcluded: number;
              lastEvidenceAt: string | null; topicIds: string[] }[];
  thresholds: { strong: number; needsReview: number; minEvidence: number };
  disclaimer: string }                            // "Estimated from your quiz answers. AI-evaluated answers can be wrong."
interface HistoryEntry { id: string; type: "LESSON_OPENED"|"LESSON_COMPLETED"|"EXPLANATION_REQUESTED"|"QUIZ_ATTEMPTED"|"TOPIC_STATUS_CHANGED"|"PATH_GENERATED"|"HINT_USED"|"ANSWER_DISPUTED";
  title: string; ref: { type: string; id: string }; topicId: string | null; sessionId: string | null;
  payload: Record<string, unknown>; createdAt: string }
interface SessionView { id: string; startedAt: string; endedAt: string | null; activeSeconds: number; eventCount: number }
interface Recommendation { kind: "NEXT_TOPIC" | "REVIEW_WEAK_CONCEPT" | "REVISIT_STALE_TOPIC"; topicId: string; title: string;
  reasons: { code: "NEXT_IN_PATH" | "PREREQS_DONE" | "WEAK_CONCEPT" | "STALE"; facts: Record<string, unknown> }[];
  reasonText: string; coachNote: string | null }
interface DashboardView { continueLearning: LessonListItem | null; recommendations: (Recommendation & { projectId: string; projectName: string })[];
  projects: (ProjectSummary & { progress: { completed: number; total: number } })[];
  recentActivity: (HistoryEntry & { projectId: string; projectName: string })[] }
```

---

**Caches (P10-14):** `GET /system/caches` → `CacheUsage { embeddingEntries, embeddingBytes, analysisEntries, analysisBytes }` · `POST /system/caches/clear { confirm: true }` → `CacheUsage` (409 `CONFIRMATION_REQUIRED` without `confirm`). Clearing only removes reuse caches; project indexes keep their vectors.

## 10. AI settings

```ts
type TaskType = "TUTOR_CHAT"|"EXPLANATION"|"EXPLANATION_DEEP"|"LESSON_GENERATION"|"QUIZ_GENERATION"|"QUIZ_VERIFICATION"|"ANSWER_EVALUATION"|"QUICK_TASK"|"EMBEDDING";
interface AiStatus { state: "READY" | "DEGRADED" | "UNAVAILABLE"; ollamaReachable: boolean; ollamaVersion: string | null;
  baseUrl: string; isLoopback: boolean;
  missingModels: { task: TaskType; model: string; fallbackModel: string | null; fallbackAvailable: boolean }[]; /* P2: fallback info so clients decide like the router */
  loadedModels: string[]; checkedAt: string }
interface ModelInfo { name: string; digest: string; sizeBytes: number; family: string | null; parameterSize: string | null;
  quantization: string | null; capabilities: string[]; contextLength: number | null; embeddingDim: number | null;
  thinking: "ALWAYS" | "OPTIONAL" | "NONE"; assignedTo: TaskType[]; estimatedResidentBytesAtDefaultCtx: number | null }
interface ConnectionSettings { version: number; baseUrl: string; isLoopback: boolean }
interface ModelRoute { taskType: TaskType; model: string; fallbackModel: string | null;
  temperature: number | null; numCtx: number | null; numPredict: number | null; seed: number | null; think: boolean | null;
  embeddingDim: number | null /* EMBEDDING only, set from probe */; status: "OK" | "MISSING" | "INCOMPATIBLE" | "FALLBACK" }
interface RoutingSettings { version: number; routes: ModelRoute[] }
interface RuntimeSettings { version: number; memoryMode: "BALANCED" | "LOW_MEMORY" | "PERFORMANCE"; keepAlive: string;
  memoryCeilingBytes: number; maxConcurrentGenerations: number; thinkingAllowanceTokens: number;
  warmOnOpen: boolean; prefetchNextLesson: boolean; showThinking: boolean; coachNotesEnabled: boolean }
interface SettingsWarning { code: "REINDEX_REQUIRED" | "NON_LOOPBACK_URL" | "HIGH_CONCURRENCY" | "MEMORY_CEILING_EXCEEDED" | "MODEL_ALWAYS_THINKS"; message: string }
```

| Method & path | Request | Response / errors |
|---|---|---|
| `GET /ai/status` | — | `AiStatus` (cached ≤ 10 s) |
| `GET /ai/models` | — | `ModelInfo[]` (from `model_profile`, refreshed if > 30 s old) · 503 `AI_UNAVAILABLE` |
| `POST /ai/models/refresh` | — | `ModelInfo[]` (forces `/api/tags` + `/api/show`. Embedding models get a dimension probe) |
| `GET /ai/models/loaded` | — | `{ name, sizeBytes, sizeVramBytes, expiresAt, contextLength }[]` |
| `POST /ai/models/{model}/unload` | — | 204 |
| `GET /ai/connection` | — | `ConnectionSettings` (+ `ETag`) |
| `PUT /ai/connection` | `{ baseUrl: string; confirmNonLoopback?: boolean }` (+ `If-Match`) | `{ settings, warnings }` · 422 `OLLAMA_URL_INVALID` · 409 `CONFIRMATION_REQUIRED` (non-loopback without confirmation) |
| `POST /ai/connection/test` | `{ baseUrl: string }` | `{ reachable, version, latencyMs, isLoopback, error }` (doesn't save) |
| `GET /ai/routing` | — | `RoutingSettings` |
| `PUT /ai/routing` | `RoutingSettings` (all routes) | `{ settings, warnings }` · 422 `MODEL_NOT_INSTALLED` / `MODEL_INCOMPATIBLE` (field errors per task) · 412 |
| `PUT /ai/routing/{taskType}` | `ModelRoute` (minus status/embeddingDim) | `{ route, warnings }`. Changing `EMBEDDING` probes the dimension, marks index versions STALE, and returns `REINDEX_REQUIRED` |
| `GET /ai/runtime` / `PUT /ai/runtime` | `RuntimeSettings` | `{ settings, warnings }` |
| `POST /ai/health-check` | `{ tasks?: TaskType[] }` | `HealthReport` (sequential probes, MODEL_ROUTING §7.3) |
| `GET /ai/settings` | — | `{ connection, routing, runtime, status }` |
| `POST /generations/{generationId}/cancel` | — | 202 · 404 `GENERATION_NOT_FOUND` when already finished (implemented in P2 with the gateway; §6.3) |
| `POST /ai/settings/reset` | `{ confirm: true }` | `{ connection, routing, runtime }` (re-applies seeded defaults) |

```ts
interface HealthReport { ollama: { reachable: boolean; version: string | null; latencyMs: number | null };
  tasks: { task: TaskType; model: string; installed: boolean;
           probe: { ok: boolean; loadMs: number | null; totalMs: number | null; embeddingDim: number | null; error: ProblemDetail | null };
           warnings: string[]; hint: string | null /* e.g. "ollama pull qwen3:4b" */ }[];
  overall: "PASS" | "WARN" | "FAIL"; checkedAt: string }
```
No secrets are accepted or returned. `baseUrl` with userinfo (`user:pass@`) is rejected (422).

**Implementation notes (P2):** `ModelInfo.embeddingDim` is `null` for non-embedding models. `ModelRoute` also carries a display `label`, and `HealthReport.tasks[]` also carries `label`. `probe.error` and `ConnectionTestResult.error` are `{ code, detail }` (a subset of ProblemDetail). A 400 from Ollama maps to `AI_ERROR` (no separate `AI_BAD_REQUEST`, see MODEL_ROUTING §7.7).

---

## 11. Jobs, system, error catalogue

### 11.1 Jobs
```ts
type JobType = "IMPORT_PIPELINE" | "REANALYZE" | "REINDEX" | "GENERATE_PATH" | "GENERATE_LESSON_PREFETCH" | "GENERATE_QUIZ" | "GRADE_ATTEMPT";
type JobStatus = "QUEUED" | "RUNNING" | "CANCELLING" | "SUCCEEDED" | "FAILED" | "CANCELLED" | "INTERRUPTED";
interface JobRef { id: string; type: JobType; status: JobStatus }
interface JobView extends JobRef { projectId: string | null; stage: string | null; progress: number | null;
  counters: Record<string, number>; message: string | null; error: ProblemDetail | null; resumable: boolean;
  createdAt: string; updatedAt: string; elapsedMs: number; etaMs: number | null; resultRef: { type: string; id: string } | null }
```
`GET /jobs?active=true&projectId=` → `JobView[]` · `GET /jobs/{id}` → `JobView` · `GET /jobs/{id}/events` (SSE) · `GET /jobs/{id}/log?limit&cursor` → `CursorPage<{ level, stage, message, createdAt }>` · `POST /jobs/{id}/cancel` → 202 `JobView` · `POST /jobs/{id}/resume` → 202 `JobView` / 409 `JOB_NOT_RESUMABLE`.

### 11.2 System
`GET /system/info` → `{ version, dataDir, databaseUrlRedacted, telemetry: false, networkDestinations: [{ host, purpose, when }], pgvectorVersion }` · `GET /system/errors?limit=` → recent `error_event` rows.

### 11.3 Error code catalogue
| Code | HTTP | Meaning |
|---|---|---|
| `VALIDATION_FAILED` | 400 | Field errors (`errors[]`) |
| `PATH_INVALID` | 400 | Unsafe/malformed path |
| `CSRF_HEADER_MISSING`, `HOST_NOT_ALLOWED`, `ORIGIN_NOT_ALLOWED` | 403 | Local-exposure protections |
| `PROJECT_NOT_FOUND`, `FILE_NOT_FOUND`, `SYMBOL_NOT_FOUND`, `JOB_NOT_FOUND`, `PATH_NOT_FOUND`, `MODULE_NOT_FOUND`, `TOPIC_NOT_FOUND`, `QUIZ_NOT_FOUND`, `QUESTION_NOT_FOUND`, `ATTEMPT_NOT_FOUND`, `LESSON_NOT_GENERATED`, `NARRATIVE_NOT_GENERATED`, `DEFINITION_NOT_FOUND`, `HINT_NOT_AVAILABLE`, `GENERATION_NOT_FOUND` | 404 | Unknown resource |
| `CONFIRMATION_REQUIRED` | 409 | Destructive/sensitive action without confirmation |
| `PROJECT_NOT_READY`, `QUIZ_NOT_READY` | 409 | Needs prior processing |
| `JOB_ALREADY_RUNNING`, `JOB_NOT_RESUMABLE`, `ATTEMPT_ALREADY_SUBMITTED`, `ATTEMPT_NOT_SUBMITTED`, `NOT_ENOUGH_MASTERY_DATA` | 409 | State conflicts |
| `FILE_SENSITIVE` | 409 | AI action on sensitive content (FR-083) |
| `SETTINGS_VERSION_CONFLICT` | 412 | `If-Match` mismatch |
| `IMPORT_TOO_LARGE` | 413 | Over upload limits |
| `ZIP_INVALID` | 415 | Not a ZIP |
| `GITHUB_URL_INVALID`, `MODEL_NOT_INSTALLED`, `MODEL_INCOMPATIBLE`, `OLLAMA_URL_INVALID`, `IDEMPOTENCY_KEY_REUSED` | 422 | Semantic validation |
| `GITHUB_NOT_FOUND` | 404 | Missing/private repo |
| `GITHUB_RATE_LIMITED`, `GENERATION_BUSY` | 429 | Retry later (`Retry-After`) |
| `GITHUB_UNAVAILABLE`, `AI_ERROR` | 502 | Upstream failure |
| `AI_UNAVAILABLE`, `AI_BUSY` | 503 | Ollama unreachable / queue full |
| `GENERATION_TIMEOUT` | 504 / stream `error` | Model too slow |
| `INVALID_OUTPUT`, `CONTEXT_TOO_LARGE`, `MODEL_LOAD_FAILED`, `GENERATION_INTERRUPTED` | stream `error` / job error | AI failures (MODEL_ROUTING §7.7) |
| `ZIP_UNSAFE_PATH`, `ZIP_TOO_MANY_ENTRIES`, `ZIP_BOMB_SUSPECTED`, `STORAGE_FULL` | job error | Import failures |
| `RESOURCE_NOT_FOUND`, `METHOD_NOT_ALLOWED`, `NOT_ACCEPTABLE`, `PAYLOAD_TOO_LARGE`, `UNSUPPORTED_MEDIA_TYPE` | 404 / 405 / 406 / 413 / 415 | Generic codes for framework-level errors (unknown route, wrong method, …) (added in Phase 1) |
| `INTERNAL_ERROR` | 500 | Unexpected |

## 12. Endpoint ↔ module ↔ table ownership
| Prefix | Backend module | Main tables |
|---|---|---|
| `/imports/*` | ingestion | project, project_file, job |
| `/projects` (CRUD), `/files/*` | project | project, project_file, project_language |
| `/analysis*`, `/overview`, `/technologies`, `/structure`, `/modules`, `/entry-points`, `/routes`, `/dependencies`, `/complexity`, `/diagnostics`, `/symbols*`, `/definition`, `/files/outline` | analysis (status aggregates indexing) | technology*, symbol*, symbol_relation*, file_dependency, route, entry_point, module_*, processing_diagnostic |
| `/search`, `/symbols/{id}/related` | search | chunk, chunk_embedding, symbol_relation |
| `/explanations`, `/overview/narrative`, `/chat/*`, `/concepts/explain`, `/generations/*` | explanation (+ ai) | explanation, chat_message |
| `/learner-profile`, `/learning-paths*`, `/modules/*`, `/topics/{id}` (GET) | learning | learner_*, learning_path, learning_module, topic*, concept_candidate* |
| `/topics/{id}/lesson*`, `/projects/{id}/lessons`, `/lessons/recent` | lesson | lesson, lesson_reference |
| `/topics/{id}/quizzes`, `/quizzes/*`, `/attempts/*`, `/projects/{id}/attempts`, `/quizzes/weak-areas` | assessment | quiz*, quiz_attempt, quiz_answer, answer_evaluation |
| `/topics/{id}/progress`, `/progress*`, `/recommendations`, `/dashboard` | progress | topic_progress, concept_mastery, learning_session, learning_event |
| `/ai/*` | ai | ai_runtime_config, model_route, model_profile |
| `/jobs/*` | jobs | job, job_event, idempotency_key |
| `/system/*` | observability | error_event |
