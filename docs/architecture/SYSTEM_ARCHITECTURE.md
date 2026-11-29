# CodeMentor AI — System Architecture

| | |
|---|---|
| **Version** | 1.0 (pre-implementation) · 2026-11-29 |
| **Implements** | [PRD v1.0](../product/PRD.md) · scope per [MVP_SCOPE.md](../product/MVP_SCOPE.md) |
| **Supersedes** | `docs/ARCHITECTURE.md` (M0 draft) |

**Architecture document set**

| Document | Covers |
|---|---|
| **SYSTEM_ARCHITECTURE.md** (this) | Principles, context, containers, stack, deployment, cross-cutting concerns, observability, ADRs |
| [BACKEND_ARCHITECTURE.md](BACKEND_ARCHITECTURE.md) | Spring modules, boundaries, dependency graph, persistence, jobs, events |
| [REPOSITORY_PROCESSING.md](REPOSITORY_PROCESSING.md) | Import → index pipeline, code intelligence per language, incremental re-indexing, recovery |
| [AI_ARCHITECTURE.md](AI_ARCHITECTURE.md) | Ollama integration, model router, retrieval, prompts, structured output, grounding, streaming |
| [FRONTEND_ARCHITECTURE.md](FRONTEND_ARCHITECTURE.md) | Routing, layouts, workspace, components, state, API integration, UI states |
| [API_CONTRACTS.md](../api/API_CONTRACTS.md) (supersedes `API_SPECIFICATION.md`) | REST/SSE endpoints, DTOs, errors, pagination, idempotency, async status |
| [DATABASE_DESIGN.md](../database/DATABASE_DESIGN.md) · [ENTITY_RELATIONSHIPS.md](../database/ENTITY_RELATIONSHIPS.md) · [INDEXING_STRATEGY.md](../database/INDEXING_STRATEGY.md) | Schema, ER diagrams, indexes, vector search |
| [SECURITY_ARCHITECTURE.md](SECURITY_ARCHITECTURE.md) | Threat model and controls |
| [TESTING_STRATEGY.md](TESTING_STRATEGY.md) | Test architecture across all layers |

---

## 1. Architecture principles

| # | Principle | What it means in practice |
|---|---|---|
| P1 | **Modular monolith** | One Spring Boot process, one database, one frontend. Strict module boundaries enforced by Spring Modulith tests. No microservices. A module could be extracted later, but none is planned. |
| P2 | **Local-first AI** | Ollama on `localhost` is the only inference provider. No API keys. Nothing leaves the machine except user-initiated GitHub archive downloads (PRD NFR-031). |
| P3 | **Deterministic code analysis** | Facts (files, languages, technologies, symbols, relationships, entry points) come from parsers and rules, never from an LLM. Each fact records its evidence and a confidence level. |
| P4 | **AI-assisted educational content** | The LLM explains, teaches, generates questions, and grades. It never decides what exists in the project. |
| P5 | **Evidence-grounded generation** | Every AI call is assembled from labelled evidence blocks. Citations refer to those blocks and are validated before display. Code excerpts are inserted by the system, not generated. |
| P6 | **Separation of concerns** | Each module owns its data and exposes a narrow API. The web layer, application services, domain logic, and infrastructure adapters are layered inside each module. |
| P7 | **Secure repository processing** | Imported content is untrusted data: never executed, always path-guarded, secrets excluded from AI, LLM output never triggers actions. |
| P8 | **Incremental indexing** | Analysis, chunks, and embeddings are keyed by content hash + processor version, so unchanged work is reused. Re-indexing builds a new index version and swaps atomically. |
| P9 | **Extensibility** | Extension points are explicit interfaces: `LanguageAnalyzer`, `FrameworkDetector`, `TechnologyRule`, `LlmProvider`, `ConceptRule`, and prompt templates as versioned resources. |
| P10 | **Maintainability** | Boring, well-supported technology. Thin custom code where frameworks would hide important behaviour (e.g. the Ollama client). Documentation is updated in the same change. |
| P11 | **Testability** | Pure-logic cores (parsers, chunkers, validators, graders) have no I/O. I/O adapters are behind interfaces. Ollama is stubbed with WireMock. PostgreSQL runs via Testcontainers. |
| P12 | **Resource consciousness** | Bounded thread pools. At most one concurrent LLM generation by default. Models are unloaded when idle. Never load all models at once. |

---

## 2. System context

```mermaid
flowchart LR
    user([Learner<br/>student / junior dev / AI-assisted dev])
    subgraph laptop[User's machine]
        cm[CodeMentor AI<br/>web app + backend + database]
        ollama[Ollama<br/>local LLM runtime]
        fs[(Local filesystem<br/>~/.codementor/data)]
    end
    gh[(GitHub<br/>api.github.com / codeload.github.com)]

    user -- browser --> cm
    cm -- HTTP localhost:11434<br/>chat / embed / tags / ps --> ollama
    cm -- read/write project workspaces --> fs
    cm -. user-initiated public archive download only .-> gh
```

**Trust boundaries:** (1) browser ↔ backend (same machine, loopback only); (2) backend ↔ imported repository content (**untrusted data**); (3) backend ↔ Ollama (trusted local process, but model output is untrusted text); (4) backend ↔ GitHub (external network, response is untrusted).

---

## 3. Containers

```mermaid
flowchart TB
    subgraph host[Host machine]
        browser[Browser]
        subgraph compose[Docker Compose / native dev processes]
            fe["Frontend<br/>Next.js (TypeScript)<br/>:3000 · 127.0.0.1"]
            be["Backend<br/>Spring Boot (Java 21)<br/>:8080 · 127.0.0.1"]
            db[("PostgreSQL 17 + pgvector<br/>:5432 · 127.0.0.1")]
        end
        ollama["Ollama (native, Metal/GPU)<br/>:11434"]
        data[("Data directory<br/>projects/{id}/source (read-only after import)<br/>projects/{id}/tmp")]
    end

    browser -->|HTML/JS| fe
    browser -->|"REST JSON + SSE<br/>/api/v1"| be
    be -->|JDBC| db
    be -->|"HTTP (RestClient / WebClient)"| ollama
    be -->|"java.nio via PathGuard"| data
```

| Container | Responsibility | Technology |
|---|---|---|
| Frontend | UI only. No business logic, no direct Ollama access. Talks to the backend REST/SSE API. | Next.js (App Router), TypeScript, Tailwind CSS, shadcn/ui, Monaco Editor, React Flow, TanStack Query |
| Backend | All business logic: import, analysis, indexing, retrieval, AI orchestration, learning, assessment, progress. | Java 21, Spring Boot, Spring Web (MVC) + SSE, Spring Data JPA, Spring Security, Spring Modulith, Flyway |
| Database | Relational data, full-text search, vector search. One schema, owned per-module by table prefix. | PostgreSQL 17, pgvector (HNSW) |
| Ollama | Local inference: chat/generate, embeddings, model management. | Ollama (host-native) |
| Data directory | Extracted project sources and temporary import files. | Local filesystem |

**Why the browser calls the backend directly (not through Next.js):** the frontend is a client-rendered app (FRONTEND_ARCHITECTURE §1). Direct calls avoid proxy buffering problems with SSE streams. CORS is restricted to the frontend origin, and a custom header is required on mutations (SECURITY_ARCHITECTURE §8).

---

## 4. Technology stack

Versions are pinned exactly at Milestone M1 (latest stable at that time) and recorded in `README.md`.

| Layer | Choice | Notes |
|---|---|---|
| Language/runtime | Java 21 (LTS) | Virtual threads used for blocking I/O tasks (Ollama HTTP, file I/O) |
| Backend framework | Spring Boot 3.x/4.x (latest stable at M1) | Web MVC, Validation, Data JPA, Security, Actuator |
| Modularity | Spring Modulith | Boundary verification, application events, event publication registry |
| Persistence | Spring Data JPA (Hibernate) + JDBC templates for bulk/vector queries | Flyway migrations. pgvector-java for the `vector` type |
| Java parsing | JavaParser | Pure Java, no native code |
| JS/TS parsing | Tree-sitter (JNI binding `io.github.bonede:tree-sitter` + JS/TS grammars) | Spike in M4. Fallback: TypeScript compiler API subprocess (REPOSITORY_PROCESSING §6.4) |
| JSON Schema | networknt json-schema-validator | Validates structured LLM output |
| API docs | springdoc-openapi | OpenAPI 3.1 → generated TS types |
| Frontend | Next.js (App Router), React, TypeScript (strict) | Client-rendered app shell, `output: "standalone"` |
| UI | Tailwind CSS, shadcn/ui (Radix), lucide-react | |
| Code viewer | Monaco Editor (`@monaco-editor/react`) | Read-only |
| Graphs | React Flow (`@xyflow/react`) + dagre/elk layout | Module dependency graph |
| Data fetching | TanStack Query, native `fetch`, `EventSource`/fetch-stream for SSE | |
| Markdown | react-markdown + remark-gfm + rehype-sanitize | No raw HTML |
| Database | PostgreSQL 17 + pgvector | Image `pgvector/pgvector:pg17` pinned by digest at M1 |
| AI runtime | Ollama | Models: qwen3:4b, qwen2.5:7b, gemma3:4b, llama3.2:3b, bge-m3 |
| Containers | Docker, Docker Compose | DB always. App images optional (`--profile app`) |
| Testing | JUnit 5, AssertJ, Mockito, Testcontainers, WireMock, Spring Modulith test, Vitest, Testing Library, MSW, Playwright, axe-core | See TESTING_STRATEGY |

---

## 5. Deployment & runtime topology

### 5.1 Development mode (primary)
```
docker compose up -d db                 # PostgreSQL + pgvector on 127.0.0.1:5432
ollama serve                            # or the Ollama desktop app
cd backend  && ./mvnw spring-boot:run   # 127.0.0.1:8080
cd frontend && pnpm dev                 # 127.0.0.1:3000  (next dev -H 127.0.0.1)
```

### 5.2 Full-stack Docker mode
`docker compose --profile app up` builds and runs the backend and frontend images too. Ollama stays on the host. The backend reaches it at `http://host.docker.internal:11434`. Published ports are bound to `127.0.0.1` only. The data directory is a named volume or bind mount.

### 5.3 Configuration
Spring `application.yml` with environment overrides (`CODEMENTOR_*`). Key settings:

| Property | Default | Purpose |
|---|---|---|
| `codementor.data-dir` | `~/.codementor/data` | Project workspaces (FR-155) |
| `codementor.server.allowed-hosts` | `localhost,127.0.0.1` | Host-header allow-list (DNS-rebinding defence) |
| `codementor.cors.allowed-origin` | `http://localhost:3000` | Frontend origin |
| `codementor.import.max-upload-bytes` / `max-uncompressed-bytes` / `max-entries` / `max-ratio` / `max-file-bytes` | 200 MB / 1 GB / 50 000 / 100 / 1 MB | FR-002, FR-005, FR-012 |
| `codementor.jobs.pipeline-concurrency` | 1 | Concurrent import/index pipelines |
| `codementor.analysis.threads` | cores / 2 | NFR-072 |
| `codementor.ai.*` | see AI_ARCHITECTURE §3 | Defaults. Runtime values live in `ai_runtime_config` / `model_route` and are editable in the UI |
| `spring.datasource.*` | from `.env` | DB credentials, never committed |

### 5.4 Resource budget (reference machine, 16 GB)
| Component | Budget |
|---|---|
| Backend JVM | `-Xmx1g` default (configurable). Virtual threads for I/O |
| PostgreSQL | ~300–600 MB (`shared_buffers=256MB`) |
| Frontend (prod server) | ~150 MB (dev mode is more) |
| Ollama | qwen3:4b ≈ 3–4 GB, bge-m3 ≈ 1.2 GB, qwen2.5:7b ≈ 5–6 GB (only when evaluating). Default: one generation model + embedding model resident |

These are design estimates. M2 and M10 measure the real numbers and record them in `docs/MODEL_EVALUATION.md` and the README.

---

## 6. Cross-cutting concerns

| Concern | Approach | Detail |
|---|---|---|
| Module boundaries | Spring Modulith `ApplicationModules.verify()` in the test suite | BACKEND §2 |
| Long-running work | DB-backed job registry, bounded executors, SSE progress, cancel/resume | BACKEND §6, REPOSITORY_PROCESSING §8 |
| Inter-module communication | Synchronous calls via module APIs for queries. Spring application events (transactional, with the Modulith event publication registry) for reactions | BACKEND §5 |
| Error model | RFC 9457 Problem Details + stable `code` + `correlationId` | API_CONTRACTS §2.4 |
| Validation | Bean Validation on DTOs + domain invariants in services | API_CONTRACTS §2.5 |
| Security | Loopback binding, Host allow-list, CORS, custom-header CSRF defence, PathGuard, secret masking, sanitised rendering | SECURITY_ARCHITECTURE |
| AI grounding | Evidence blocks, citation validation, verbatim excerpt insertion | AI_ARCHITECTURE §8 |
| Configuration | Spring properties for boot-time defaults. `ai_runtime_config` / `model_route` tables for user-editable runtime settings | §5.3 |
| Time & IDs | UUIDv7 primary keys (time-ordered). All timestamps `timestamptz` in UTC | BACKEND §4 |
| Internationalisation | English only in the MVP. Prompts take a `language` parameter for later (PRD Q2) | — |

---

## 7. Observability

Goal: make processing and AI behaviour **inspectable locally** for troubleshooting and model evaluation, **without** logging source code, secrets, or learner answers. Nothing is sent off the machine (PRD NFR-030).

### 7.1 Logging
- **Format:** structured logs (SLF4J + Logback). Console in human format for dev. JSON format optional (`CODEMENTOR_LOG_FORMAT=json`). Rolling file at `{data-dir}/logs/codementor.log` (10 × 10 MB).
- **Correlation:** every HTTP request gets a `correlationId` (from `X-Correlation-Id` or generated), put in MDC, returned in a response header and in Problem Details. Jobs carry `jobId` and `projectId` in MDC. AI calls carry `generationId`.
- **Redaction rules (NFR-091):**
  - Never log file contents, chunk text, prompts, model responses, or quiz answers at INFO/WARN/ERROR.
  - A `DEBUG`-only, explicitly enabled flag (`codementor.ai.log-prompts=false` by default) can log prompts for local debugging. A startup warning is printed when it's enabled.
  - File paths are logged (they're needed for diagnostics). Secret-scanner matches are logged as `{file, rule, line}` only, never the value.
  - A Logback `MaskingConverter` applies the secret patterns (SECURITY §6) to every log message as a final safety net.

### 7.2 Processing status (import, analysis, indexing)
- `job` table: type, status, stage, progress (0–1), counters (`filesTotal`, `filesDone`, `chunksTotal`, `chunksEmbedded`), `message`, `errorCode`, timestamps.
- `job_event` table: append-only stage transitions and warnings (e.g. "42 files skipped: binary"), kept for 30 days.
- Live updates via SSE `GET /api/v1/jobs/{id}/events`. UI: global job indicator + per-project status (PRD FR-017, FR-047, FR-151).
- Per-file diagnostics are stored on `project_file.diagnostic` (parse errors, encoding problems) and surfaced in the Overview indexing panel.

### 7.3 AI generation logs
`ai_generation_log` (metadata only):

| Field | Example |
|---|---|
| `id`, `created_at`, `project_id` | |
| `task_type`, `model`, `prompt_template_id`, `prompt_template_version` | `EXPLANATION`, `qwen3:4b`, `explanation.symbol`, `3` |
| `input_tokens`, `output_tokens` (from Ollama `prompt_eval_count`/`eval_count`) | 3120, 540 |
| `load_ms`, `first_token_ms`, `total_ms` (from Ollama `load_duration` etc. + wall clock) | |
| `outcome` | `OK`, `CANCELLED`, `TIMEOUT`, `INVALID_OUTPUT`, `REPAIRED`, `MODEL_UNAVAILABLE`, `ERROR` |
| `schema_errors_count`, `repair_attempted` | |
| `citations_total`, `citations_invalid`, `anchors_invalid` | 7, 1, 0 |
| `evidence_blocks`, `retrieval_top_score` | 9, 0.71 |

No prompt or response text is stored. This table powers the model evaluation (PRD G3–G5) and the "invalid citations per model" signal for routing (PRD RISK-02).

### 7.4 Model health
- `GET /api/v1/ai/status` (cheap, cached 10 s): Ollama reachable + version, assigned models present. Drives the global indicator (FR-136).
- `POST /api/v1/ai/health-check` (explicit): probes each assigned model (1-token generation or a single embedding) and records latency (FR-135).
- A background poller (every 30 s while any client is connected, otherwise paused) updates the status, so degraded mode is detected promptly (FR-141).

### 7.5 Error tracking
- Unhandled exceptions are logged once with the correlation ID and stack trace (server side only) and mapped to Problem Details with a safe message (FR-154).
- The `error_event` table keeps the last 500 errors (code, correlationId, endpoint/job, timestamp, exception class), viewable at `GET /api/v1/system/errors` for local troubleshooting. No external crash reporting.

### 7.6 Performance measurements
- **Micrometer** metrics via Actuator (`/actuator/metrics`, `/actuator/prometheus` optional, loopback only): HTTP latency histograms, job stage durations, files/s parsed, chunks/s embedded, retrieval latency, LLM time-to-first-token and tokens/s per model, generation queue wait time, JVM memory.
- Stage timings are also persisted on the job (`stage_timings jsonb`) so NFR-001 and NFR-004 can be verified from the UI and in tests.
- A **benchmark harness** (`backend/src/test/.../perf`, tag `perf`) runs the pipeline on fixture projects of known sizes and records results in `docs/PERFORMANCE.md` at M4/M5/M10.

---

## 8. Architecture decision records

ADR-1 to ADR-7 from the M0 draft are carried forward, and ADR-8 onward are new.

| ADR | Decision | Rationale | Trade-off |
|---|---|---|---|
| ADR-1 | **Modular monolith with Spring Modulith** | Enforced boundaries + events without distributed-system cost | Single deployable. Modules share one DB and one process |
| ADR-2 | **JavaParser for Java, Tree-sitter for JS/TS, behind `LanguageAnalyzer`** | Most reliable pure-Java parser for Java. Fast, error-tolerant JS/TS parsing with a path to more languages | JNI binding risk on Java 21 (official `jtreesitter` needs Java 22+). Spike + fallback planned |
| ADR-3 | **PostgreSQL + pgvector for everything** | One store for relational, FTS, and vectors | Not a dedicated vector DB, but sufficient for per-project scale (≤ ~10⁵ chunks) |
| ADR-4 | **Ollama native on the host, not in Compose** | GPU/Metal acceleration on macOS | Users must install Ollama separately |
| ADR-5 | **Thin custom Ollama client instead of Spring AI** | Exact control of `format` schemas, `think`, `keep_alive`, streaming, cancellation. Easy to stub | We maintain ~500 lines of client code |
| ADR-6 | **Single local user, no login** | Local-first use case | Not suitable for shared servers until Phase 3 |
| ADR-7 | **Pin exact versions at M1** | Reproducible builds | Deliberate upgrades needed |
| ADR-8 | **Evidence-ID citations** (`[E3]`, `[E3:12-18]`) instead of asking small models to reproduce file paths | Small models frequently garble paths. Evidence IDs are short, checkable against the context sent, and mapped back to `path:lines` by the system. Literal `[path:start-end]` citations are also accepted and validated. Refines PRD FR-077 | Model must follow a citation convention. Measured per model in evaluation |
| ADR-9 | **System-inserted code excerpts** (`{{excerpt:E2:12-20}}` placeholders) | Guarantees lessons/quizzes show real code (FR-059, FR-093) | Model can only reference code from provided evidence |
| ADR-10 | **Client-rendered Next.js app calling the backend directly** | Data lives in a local backend. SSR adds nothing. Avoids SSE proxy buffering | Needs CORS + custom-header CSRF defence. No SEO (irrelevant) |
| ADR-11 | **Lightweight, confidence-labelled relationship resolution** instead of full type resolution | Predictable, fast, works without dependency JARs or `node_modules`. Honest about uncertainty | Some calls stay unresolved or ambiguous. Documented per language |
| ADR-12 | **Content-addressed incremental indexing** (file hash + processor version, embedding cache by chunk hash + model) | Re-index and duplicate imports reuse prior work. Enables Phase 2 refresh | Extra cache table and versioning discipline |
| ADR-13 | **Cross-module foreign keys to `project` with `ON DELETE CASCADE`** | Reliable, atomic project deletion (FR-019, NFR-033) in one schema | Couples module tables to `project` at DB level (acceptable: `project` is the root aggregate, and modules depend on it in code too) |
| ADR-14 | **SSE (not WebSockets) for streaming and progress** | One-way server→client streams are all we need. Works with plain HTTP and Spring MVC | No client→server messages over the stream. Cancellation is a separate POST |
| ADR-15 | **Host-header allow-list + loopback binding** | Defends local services against DNS rebinding and LAN exposure | Users accessing from another device must change config explicitly |

---

## 9. Known limitations (architecture level)

1. **Static analysis only, not compiler-level.** No full type inference, no generic or overload resolution beyond arity, no dynamic dispatch resolution, no runtime behaviour. Relationships carry confidence labels (REPOSITORY_PROCESSING §6).
2. **Local model quality bounds the teaching quality.** Validation guarantees *references* are real, not that *explanations* are correct. Mitigated by grounding, evaluation, and user-swappable models.
3. **Single-user, single-machine.** No auth, sync, or sharing.
4. **Approximate token counting** (character-based estimate per model family). Context budgets keep a safety margin.
5. **Secret detection is best-effort** (pattern + entropy). Data stays local regardless.
6. **macOS is the primary target.** Linux and Windows (WSL2) are best-effort in the MVP.
