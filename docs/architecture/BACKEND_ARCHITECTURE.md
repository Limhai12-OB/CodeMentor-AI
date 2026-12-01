# CodeMentor AI — Backend Architecture

Version 1.0 · 2026-11-29 · Part of the [architecture set](SYSTEM_ARCHITECTURE.md) · Implements [PRD](../product/PRD.md)

## 1. Overview

One Spring Boot application (`com.codementor`), organised as a **modular monolith**. Each top-level package under `com.codementor` is a **Spring Modulith application module**. Modules:
- expose a public API only through their root package (services, DTOs/records, events) and an explicit `api` sub-package where useful,
- keep everything else in `internal` sub-packages (not accessible from other modules, verified by tests),
- own their database tables (prefix-free names, but ownership documented in §4),
- communicate synchronously through API services for queries/commands, and asynchronously through **application events** for reactions.

## 2. Modules

The prompt's 14 concerns map onto 17 modules. Some concerns are split for acyclicity (e.g. *grounding* is extracted so explanation, lessons, and assessment can share it). Some are merged where splitting would add only ceremony (e.g. *Project Management* + file access = `project`).

| Module (package) | Concern(s) | Responsibilities | Owns tables | PRD |
|---|---|---|---|---|
| `shared` | Infrastructure | Kernel: ID type (UUIDv7), `ProjectId`, error codes and `DomainException`, Problem Details mapping, pagination types, time source, config properties base. **No business logic.** Declared a Modulith *shared module* | — | FR-154 |
| `security` | Security | Web security config (Spring Security filter chain, CORS, Host allow-list, custom-header CSRF check, security headers), **SecretScanner**, **SecretMasker**, sensitive filename rules, log masking converter | — | FR-013–015, NFR-023 |
| `workspace` | Infrastructure | Data directory layout, **PathGuard** (sole gateway to project files), safe file reading (encoding detection, size caps), workspace creation/deletion, temp files | — | NFR-021, FR-155 |
| `jobs` | Infrastructure | Job registry, executors, progress reporting, cancellation tokens, resume, SSE progress streams, startup recovery | `job`, `job_event` | FR-017, FR-151, NFR-010 |
| `observability` | Infrastructure | Correlation-ID filter, `error_event` recorder, metrics registration helpers, system info endpoint | `error_event` | NFR-090 |
| `ai` | AI Model Management | `LlmProvider` + Ollama adapter, **ModelRouter**, AI settings, health checks, generation gate (concurrency), keep-alive/unload policy, prompt template registry, structured-output runner (schema validate + repair), streaming + cancellation, `ai_generation_log` | `ai_runtime_config`, `model_route`, `model_profile`, `ai_generation_log` | FR-131–142 |
| `project` | Project Management | Project aggregate (metadata, status, lifecycle), project list/rename/delete, file inventory (`project_file`), file tree & content API (masked), duplicate detection queries, `ProjectDeleted` event | `project`, `project_file` | FR-016, FR-019, FR-020, FR-071, FR-072 |
| `ingestion` | Repository Import | ZIP upload intake, GitHub URL validation + archive download, **SafeZipExtractor**, ignore rules, binary detection, secret scan pass, import job stages EXTRACTING/SCANNING, publishes `ProjectSourceReady` | — (writes via `project` API) | FR-001–015, FR-017, FR-018 |
| `codeintel` | Code Intelligence | **Pure library module**: `LanguageAnalyzer` SPI + Java (JavaParser) and JS/TS (Tree-sitter) analyzers, framework pattern extractors, language detection. Input: file path + text. Output: `FileAnalysis` (symbols, imports, exports, relations, routes, diagnostics). No persistence, no Spring beans beyond registration | — | FR-021, FR-025–027 |
| `analysis` | Repository Analysis | Orchestrates the ANALYZING stage: runs `codeintel` over files, persists symbols/relations, cross-file **resolution** (imports, calls, inheritance), technology detection, file roles, entry points, module graph + metrics, complexity indicators, overview facts | `technology`, `symbol`, `symbol_relation`, `file_dependency`, `external_dependency`, `entry_point`, `route`, `module_node`, `module_edge`, `file_analysis_cache` | FR-021–032, FR-040–047 |
| `indexing` | Code Indexing | Chunking, index versions, embedding pipeline (batched, resumable), embedding cache, FTS vectors, atomic index swap, staleness on model change | `index_version`, `chunk`, `embedding_cache` | FR-033, FR-034, FR-039 |
| `search` | Semantic Search | Keyword (FTS), vector, hybrid (RRF) retrieval. Filters. Result snippets. Retrieval API with token budget + provenance for AI modules | — (reads `chunk` via `indexing` API) | FR-035–038 |
| `grounding` | (shared by Lesson/Explanation/Assessment) | **ContextAssembler** (evidence blocks, token budgets), **CitationParser/Validator**, **AnchorValidator**, **ExcerptRenderer** (verbatim insertion), low-evidence detection | — | FR-055, FR-059, FR-077, FR-081, FR-093 |
| `explanation` | Code Explanation | Deep Dive explanations (file/symbol/range, depth), explanation cache, project tutor chat, Overview AI narrative, concept quick-explanations | `explanation`, `chat_message` | FR-048, FR-075–083 |
| `learning` | Learning Path | Onboarding profile, **ConceptCatalogue** + concept candidates, path generation (structured), modules, topics, anchors, prerequisite DAG repair, personalisation, path archive | `learner_profile`, `learning_path`, `learning_module`, `topic`, `topic_anchor`, `concept_candidate` | FR-051–057, FR-061, FR-062 |
| `lesson` | Lesson Generation | On-demand lesson generation (streamed), lesson versions (keep old until new succeeds), lesson cache invalidation | `lesson` | FR-059, FR-060 |
| `assessment` | Practice & Assessment | Quiz generation + validation, question bank per quiz, attempts, deterministic grading, rubric grading (LLM), disputes, pending evaluations, weak-area quizzes | `quiz`, `quiz_question`, `quiz_attempt`, `quiz_answer` | FR-091–100 |
| `progress` | Learning Progress | Learning history (event-sourced from other modules' events), topic status, concept mastery, recommendations, dashboard, reset | `learning_event`, `topic_progress`, `concept_mastery` | FR-058, FR-111–119 |

### 2.1 Module dependency diagram

Arrows mean "depends on (calls API of / listens to events of)". `shared` is used by all modules and omitted for readability. The graph is a DAG, verified by `ApplicationModules.of(CodeMentorApplication.class).verify()`.

```mermaid
flowchart BT
    security --> shared
    workspace --> shared
    jobs --> shared
    observability --> shared
    ai --> shared
    codeintel --> shared

    project --> workspace
    project --> security

    ingestion --> project
    ingestion --> workspace
    ingestion --> security
    ingestion --> jobs

    analysis --> ingestion
    analysis --> project
    analysis --> codeintel
    analysis --> workspace
    analysis --> jobs

    indexing --> analysis
    indexing --> project
    indexing --> ai
    indexing --> security
    indexing --> jobs

    search --> indexing
    search --> ai

    grounding --> search
    grounding --> analysis
    grounding --> workspace
    grounding --> ai

    explanation --> grounding
    explanation --> analysis
    explanation --> indexing
    explanation --> ai

    learning --> grounding
    learning --> analysis
    learning --> ai
    learning --> jobs

    lesson --> learning
    lesson --> grounding
    lesson --> ai

    assessment --> learning
    assessment --> grounding
    assessment --> ai
    assessment --> jobs

    progress --> learning
    progress --> lesson
    progress --> assessment
    progress --> explanation
```

**Layering (bottom → top):**
1. **Kernel & infrastructure:** `shared`, `security`, `workspace`, `jobs`, `observability`, `ai`, `codeintel`.
2. **Project & processing:** `project` → `ingestion` → `analysis` → `indexing` → `search`.
3. **Grounding:** `grounding`.
4. **Learning experience:** `explanation`, `learning` → `lesson`, `assessment`.
5. **Learner state:** `progress`.

**Cycle-prevention rules**
- A module may only depend on modules in the same or a lower layer. Same-layer dependencies must follow the arrows above.
- "Upward" needs are met with **events**. Example: `indexing` must know when analysis finished. It listens to `analysis`'s `ProjectAnalyzed`, which is allowed because `indexing → analysis`. `analysis` never calls `indexing`.
- Project deletion: `project` publishes `ProjectDeleted`. Higher modules clean up anything outside the DB cascade (e.g. in-memory caches, running jobs) by listening. `project` knows nothing about them.
- Topic status lives in `progress` (top layer), so `learning` and `lesson` never need to call `progress`.
- Any new dependency must be added to this diagram in the same PR. The Modulith test fails on undeclared cycles.

### 2.2 Module API declaration
Each module root package contains its public types. Example:

```
com.codementor.analysis
├── AnalysisFacade.java              // public API (queries: symbols, files graph, technologies, overview facts)
├── ProjectAnalyzed.java             // public event (record)
├── dto/ SymbolView, TechnologyView, OverviewFacts, ...   // public records
└── internal/
    ├── pipeline/ AnalysisStage, ResolutionService, ...
    ├── tech/ TechnologyDetector, rules/...
    ├── graph/ ModuleGraphBuilder, Centrality
    ├── persistence/ SymbolEntity, SymbolRepository, ...
    └── web/ AnalysisController           // REST controllers live inside their module
```

`@ApplicationModule(allowedDependencies = {...})` is declared in each module's `package-info.java`, so the allowed list is explicit and reviewable.

## 3. Internal layering of a module

```mermaid
flowchart LR
    web["web<br/>@RestController, request/response DTOs,<br/>validation, SSE emitters"] --> app["application<br/>use-case services, transactions,<br/>event publishing"]
    app --> domain["domain<br/>entities, value objects, pure logic<br/>(graders, validators, rules)"]
    app --> port["ports<br/>interfaces (e.g. LlmProvider, FileReader)"]
    adapter["adapters / persistence<br/>JPA repositories, JDBC queries,<br/>HTTP clients"] --> port
    adapter --> domain
```

- Controllers never touch repositories directly.
- Pure logic (e.g. `RrfFuser`, `CitationValidator`, `DeterministicGrader`, `PrerequisiteDagRepairer`, chunkers, parsers) has no Spring or I/O dependencies, so it's unit-testable in isolation.
- Transactions are declared at the application-service level. Long jobs commit in batches (e.g. every 500 symbols, 64 chunks) so progress survives crashes.

## 4. Persistence

### 4.1 Approach
- **One PostgreSQL schema** (`public`), **Flyway** migrations in `backend/src/main/resources/db/migration`, named `V{n}__{module}_{description}.sql`.
- **Spring Data JPA** for aggregates and CRUD. **JdbcTemplate / JdbcClient** for bulk inserts (symbols, chunks via batch insert or `COPY`), vector queries, and FTS queries where JPA adds no value.
- Primary keys: `uuid` (UUIDv7, generated in the application). Timestamps: `timestamptz`.
- Every project-scoped table has `project_id uuid not null references project(id) on delete cascade` (ADR-13) and an index on it.
- `user_id` columns exist on learner tables (`learner_profile`, `learning_path`, `quiz_attempt`, `topic_progress`, `concept_mastery`, `learning_event`, `chat_message`) with the constant local user ID in the MVP (ADR-6).
- Enum columns are stored as `text` with `CHECK` constraints (readable and migration-friendly).

### 4.2 Table ownership & key columns

> **Superseded by [`docs/database/DATABASE_DESIGN.md`](../database/DATABASE_DESIGN.md)** (authoritative schema, 2026-11-29: normalised references, sessions, evaluations, and AI config tables). The table below is kept as an orientation summary only.

| Module | Table | Key columns (abridged) |
|---|---|---|
| jobs | `job` | id, project_id NULL, type, status, stage, progress, counters jsonb, stage_timings jsonb, message, error_code, cancel_requested, resume_token jsonb, created_at, updated_at |
| jobs | `job_event` | id, job_id, level, stage, message, created_at |
| observability | `error_event` | id, code, correlation_id, source, exception_class, created_at |
| ai | `ai_runtime_config`, `model_route`, `model_profile` | See DATABASE_DESIGN §9 |
| ai | `ai_generation_log` | see SYSTEM_ARCHITECTURE §7.3 |
| project | `project` | id, name, source_type, source_url, source_ref, commit_sha, archive_sha256, status, active_index_version_id NULL, size_bytes, counts jsonb, languages jsonb, created_at, analyzed_at, indexed_at, last_opened_at |
| project | `project_file` | id, project_id, path, parent_path, language, role, size_bytes, sha256, line_count, is_binary, is_ignored, ignore_reason, is_sensitive, sensitive_reason, masked_ranges jsonb, diagnostic |
| analysis | `technology` | id, project_id, name, category, version, evidence_file_id, evidence_line, confidence |
| analysis | `symbol` | id, project_id, file_id, parent_id, kind, name, qualified_name, signature, start_line, end_line, modifiers jsonb, annotations jsonb, doc text, exported bool, synthetic bool |
| analysis | `symbol_relation` | id, project_id, from_symbol_id, to_symbol_id NULL, to_external text NULL, kind (EXTENDS, IMPLEMENTS, CALLS, INJECTS, ANNOTATED_WITH, RETURNS, HAS_FIELD_OF_TYPE, MAPS_ENTITY, RENDERS), confidence (EXACT, NAME_MATCH, AMBIGUOUS, UNRESOLVED), source_line |
| analysis | `file_dependency` | project_id, from_file_id, to_file_id NULL, raw_specifier, kind (IMPORT, STATIC_IMPORT, REEXPORT, DYNAMIC_IMPORT, SIDE_EFFECT), resolution (RESOLVED, EXTERNAL, UNRESOLVED), external_package |
| analysis | `external_dependency` | id, project_id, ecosystem (maven, npm), name, version, scope, manifest_file_id, line |
| analysis | `entry_point` | id, project_id, file_id, symbol_id NULL, kind, detail jsonb |
| analysis | `route` | id, project_id, framework, method, path, handler_symbol_id, file_id, line |
| analysis | `module_node` / `module_edge` | module key, label, file_count, loc, fan_in, fan_out, centrality, layer / from, to, weight |
| analysis | `file_analysis_cache` | content_sha256, language, analyzer_version, result jsonb (per-file `FileAnalysis`, reused across re-index and duplicate imports) |
| indexing | `index_version` | id, project_id, status (BUILDING, READY, STALE, FAILED), embedding_model, embedding_dim, chunker_version, created_at, completed_at |
| indexing | `chunk` | id, project_id, index_version_id, file_id, symbol_id NULL, start_line, end_line, language, kind, header text, content text, content_sha256, token_estimate, tsv tsvector, embedding vector NULL, embedding_dim int NULL |
| indexing | `embedding_cache` | content_sha256, model, dim, embedding vector, created_at (pk: content_sha256 + model) |
| explanation | `explanation` | id, project_id, target_key, content_sha256, depth, model, prompt_version, body_md, citations jsonb, evidence jsonb, limited_evidence, created_at |
| explanation | `chat_message` | id, project_id, user_id, role, content, citations jsonb, evidence jsonb, created_at |
| learning | `learner_profile` | project_id, user_id, level, familiarity jsonb, goal, focus_paths jsonb |
| learning | `concept_candidate` | id, project_id, concept_key, label, rule_id, anchors jsonb, weight |
| learning | `learning_path` | id, project_id, user_id, status (GENERATING, ACTIVE, ARCHIVED, FAILED), profile_snapshot jsonb, model, prompt_version, created_at, archived_at |
| learning | `learning_module` | id, path_id, position, title, summary |
| learning | `topic` | id, module_id, position, title, description, objectives jsonb, difficulty, est_minutes, concepts jsonb, prerequisites uuid[], optional, general_concept |
| learning | `topic_anchor` | id, topic_id, file_id, symbol_id NULL, start_line, end_line, note |
| lesson | `lesson` | id, topic_id, version, status (GENERATING, READY, FAILED, SUPERSEDED), body_md, citations jsonb, evidence jsonb, model, prompt_version, created_at |
| assessment | `quiz` | id, topic_id NULL, project_id, kind (TOPIC, WEAK_AREAS), status, model, created_at |
| assessment | `quiz_question` | id, quiz_id, position, type, prompt, excerpt_ref jsonb, options jsonb, correct jsonb, rubric jsonb, model_answer, concepts jsonb, anchors jsonb |
| assessment | `quiz_attempt` | id, quiz_id, user_id, status (IN_PROGRESS, GRADING, GRADED, PARTIALLY_PENDING), score, started_at, submitted_at |
| assessment | `quiz_answer` | id, attempt_id, question_id, answer jsonb, score NULL, status (GRADED, PENDING), feedback, misconception, disputed, dispute_reason, grader (DETERMINISTIC, model name) |
| progress | `learning_event` | id, project_id, user_id, type, ref_type, ref_id, payload jsonb, created_at |
| progress | `topic_progress` | topic_id, user_id, status, source (AUTO, MANUAL), updated_at |
| progress | `concept_mastery` | project_id, user_id, concept_key, score, evidence_count, updated_at |

### 4.3 Key indexes
- `chunk`: HNSW expression index per embedding dimension, `((embedding::vector(1024)) vector_cosine_ops) where embedding_dim = 1024` (REPOSITORY_PROCESSING §8), GIN on `tsv`, btree `(project_id, index_version_id)`, `(file_id)`.
- `symbol`: `(project_id, name)`, `(project_id, qualified_name)`, `(file_id, start_line)`.
- `project_file`: unique `(project_id, path)`, `(project_id, parent_path)` for lazy tree loading.
- `symbol_relation`: `(project_id, from_symbol_id)`, `(project_id, to_symbol_id)`.

## 5. Inter-module communication

### 5.1 Synchronous API calls
Used for queries and commands where the caller needs the result now (e.g. `grounding` → `search.retrieve(...)`, `explanation` → `analysis.symbolContext(...)`). Calls go to the target module's public facade, never to its repositories.

### 5.2 Domain events
Events are immutable records published inside transactions. Listeners use `@ApplicationModuleListener` (async, transactional, after commit). The **Spring Modulith Event Publication Registry** (JDBC) persists events so listeners are retried after a crash.

| Event | Publisher | Listeners | Purpose |
|---|---|---|---|
| `ProjectSourceReady(projectId, jobId)` | ingestion | analysis | Start ANALYZING stage |
| `ProjectAnalyzed(projectId, jobId, analysisVersion)` | analysis | indexing | Start INDEXING stage |
| `ProjectIndexed(projectId, indexVersionId)` | indexing | explanation (invalidate cache), lesson (mark citations for re-validation) | Index swap side effects |
| `ProjectDeleted(projectId)` | project | jobs (cancel running), explanation/lesson (evict caches) | Cleanup beyond DB cascade |
| `EmbeddingModelChanged(old, new)` | ai | indexing | Mark index versions STALE (FR-039) |
| `LessonViewed`, `LessonCompleted` | lesson | progress | History, topic → IN_PROGRESS / COMPLETED |
| `ExplanationGenerated` | explanation | progress | History |
| `QuizAttemptGraded(attemptId, scores per concept)` | assessment | progress | History, mastery, auto-complete topic (≥ 70%) |
| `AnswerDisputed` | assessment | progress | Recompute mastery excluding disputed |
| `LearningPathActivated/Archived` | learning | progress | History |

The pipeline is a **choreography** of events (`ProjectSourceReady → ProjectAnalyzed → ProjectIndexed`) tied together by one `job` record that each stage updates. This keeps stages decoupled while giving the user one progress view.

## 6. Jobs & concurrency

```mermaid
stateDiagram-v2
    [*] --> QUEUED
    QUEUED --> RUNNING
    RUNNING --> RUNNING: stage/progress update
    RUNNING --> SUCCEEDED
    RUNNING --> FAILED
    RUNNING --> CANCELLING: cancel requested
    CANCELLING --> CANCELLED
    RUNNING --> INTERRUPTED: app restart
    INTERRUPTED --> QUEUED: resume
    FAILED --> QUEUED: retry
    SUCCEEDED --> [*]
    CANCELLED --> [*]
```

- **Job types:** `IMPORT_PIPELINE` (EXTRACTING → SCANNING → ANALYZING → INDEXING), `REINDEX`, `GENERATE_PATH`, `GENERATE_QUIZ`, `GRADE_ATTEMPT`. Streaming generations (explanations, chat, lessons, narrative) are **not** jobs. They're request-scoped *generations* with their own cancel handle (AI_ARCHITECTURE §10).
- **Executors (bounded):**

| Executor | Size (default) | Used for |
|---|---|---|
| `pipelineExecutor` | 1 (configurable) | Import/reindex pipelines (one project at a time keeps memory predictable) |
| `analysisPool` | cores / 2 | Parallel per-file parsing inside a pipeline |
| `embeddingPool` | 1 worker sending batches of 32 to Ollama | Embedding |
| `generationGate` | semaphore with 1 permit (FR-137) | All LLM generations (jobs + streaming) |
| virtual threads | unbounded, I/O only | HTTP calls to Ollama/GitHub, SSE emitters |

- **Cancellation:** cooperative. A `CancellationToken` is checked between files, batches, and stages. LLM HTTP calls are aborted on cancel.
- **Startup recovery:** jobs found `RUNNING` at boot become `INTERRUPTED`. `IMPORT_PIPELINE`/`REINDEX` can resume from the last completed stage, with per-file/per-chunk idempotency (REPOSITORY_PROCESSING §9). Generation jobs restart from scratch.
- **Queue fairness:** generation requests wait on `generationGate` with a timeout (default 120 s), and the UI shows "waiting for model". Interactive generations (explanations/chat) get priority over background generation jobs (two-level fair queue in front of the semaphore).

### 6.1 Implementation decisions (Phase 4, approved scope)
- **Staged jobs instead of event choreography (replaces the §5.2 "import → events → analysis → indexing" chain).** A multi-stage job is assembled from `JobStage` beans contributed by several modules (`jobs.JobStage` SPI): `ingestion` (EXTRACTING 10, SCANNING 20), `analysis` (ANALYZING 30), `indexing` (INDEXING 40). They run in order inside one job, so the user sees one progress view while each module owns its stage and failure policy (`aborted(ctx, cause, cancelled)`, `afterAll(ctx)`). A stage may serve several job types (`jobTypes()`): ANALYZING and INDEXING also run in `REANALYZE`, where a failure keeps the previous facts instead of deleting the project. A job type has either one `JobHandler` or stages, never both. Dependencies stay acyclic: `jobs` knows only the SPI.
- **Embedding is a separate background `REINDEX` job.** The import's INDEXING stage builds chunks + full-text vectors (deterministic, no AI) and commits them, so keyword search works when the import finishes (FR-035). It then submits `REINDEX` for that index version: batches of 32 (halving on timeout to 8), digest-aware cache, yields to interactive generations, resumable (pending = chunks without a vector), Ollama down → backoff up to 5 min then `FAILED` with `AI_UNAVAILABLE` while the project stays `READY`. The version is swapped in atomically when every chunk has a vector (FR-039). `POST /analysis` with scope `INDEX_ONLY` runs the same job after re-chunking into a new version.
- **Known limitation:** the pipeline executor runs one job at a time (above), so a long embedding run queues a following import behind it. Revisit with M5 measurements (a separate embedding executor is the likely change).
- **Two job executors (Phase 5).** Pipeline jobs (`IMPORT_PIPELINE`, `REANALYZE`, `REINDEX`) run on the pipeline executor. AI generation jobs (`GENERATE_PATH`, and later quizzes, grading and prefetch) run on a separate single-thread executor, so a learning path can be generated while embeddings are still being computed. LLM concurrency stays bounded by the generation gate. Starting a path is refused only by a running import or re-analysis (facts changing) or another path generation; a running `REINDEX` doesn't block it.
- **Topic progress lives in `learning` for now.** The module map puts `topic_progress` in `progress`, which depends on `learning`. Topic views need the status, so the minimal progress of P5-08 (status upsert, prerequisites met, recommended next) is in `learning` to keep dependencies acyclic. The `progress` module (Phase 9) adds events, mastery and history on top, through `learning`'s public API.
- **Learning history uses one event, recorded after commit (Phase 9).**
  - **One event type:** instead of the named events in §5.2 (`LessonViewed`, `QuizAttemptGraded`, …), every publisher sends `shared.LearningActivity(type, projectId, userId, topicId, refType, refId, payload)`. Its types match the `learning_event.type` check.
  - **Publishers:**
    - learning: `TOPIC_STATUS_CHANGED` from `TopicProgressWriter`, the single writer of topic status, and `PATH_GENERATED`;
    - lesson: `LESSON_OPENED`, `LESSON_COMPLETED`;
    - explanation: `EXPLANATION_REQUESTED`, for explanations including cache hits, and for tutor questions;
    - assessment: `QUIZ_ATTEMPTED` at submission and again when pending grading ends, `HINT_USED` on first use only, and `ANSWER_DISPUTED`.
  - **Recording:** `progress.ActivityRecorder` uses `@TransactionalEventListener(AFTER_COMMIT, fallbackExecution = true)` in its own transaction, the same pattern as the other listeners. There is no Event Publication Registry, so an event can be lost if the process dies between the commit and the recording. A recording failure is logged and never fails the learner's action.
  - **Content:** payloads carry metadata only, never learner text such as answers, dispute reasons or chat messages.
- **`progress` also depends on `project` and `ai` (Phase 9).** It needs `project` for the dashboard's project list and the reset confirmation, and `ai` only for the optional coach note (AE §7.2). The weak-areas quiz reads weak concepts through `assessment.WeakConcepts`, which `progress` implements, so `assessment` never depends on `progress`.
- **Session active time (§8.7 clarification).** Only gaps of at most 5 minutes count as active time. A gap of 5–30 minutes keeps the session open but counts as a break. Over 30 minutes, the session closes at its last activity and a new one starts. A concurrent first event is caught by the one-open-session index (`ON CONFLICT … DO NOTHING`, then join).
- **Not yet implemented:** `Idempotency-Key` on `POST /analysis` (a duplicate request while a job runs gets `409 JOB_ALREADY_RUNNING`).

## 7. Web layer conventions
- Base path `/api/v1`. Controllers live in each module's `internal/web` package.
- DTOs are Java `record`s with Bean Validation. Entities are never serialised.
- SSE via `SseEmitter` (Spring MVC) on virtual threads, with heartbeats every 15 s.
- OpenAPI generated by springdoc. Frontend types generated from it (FRONTEND §7).
- Global `@RestControllerAdvice` in `shared` maps exceptions → Problem Details (API_CONTRACTS §2.4).

## 8. Extension points

| Interface | Module | Add a… | Contract |
|---|---|---|---|
| `LanguageAnalyzer` | codeintel | language | `Set<Language> languages()`, `FileAnalysis analyze(SourceFile)`, `String version()` (cache key) |
| `FrameworkExtractor` | codeintel | framework pattern | Runs on a language's AST. Emits routes/relations/annotations |
| `ImportResolver` | analysis | module system | Resolves raw import specifiers to project files for a language |
| `TechnologyRule` | analysis | technology | Matches manifest entries/files → `Technology` with evidence |
| `ConceptRule` | learning | concept | Matches facts (annotations, relations, symbols) → concept candidates |
| `LlmProvider` | ai | inference provider | chat/stream/structured/embed/list/health (Phase 3 external providers must declare `leavesMachine=true`) |
| Prompt templates | ai (resources) | prompt variant | Versioned resource files (`prompts/{id}/v{n}.md`) with declared variables + output schema |

## 9. Build & code quality
- Maven (wrapper), single module `backend/` (Modulith modules are packages, not Maven modules, to keep the build simple).
- Plugins: Spotless (google-java-format), JaCoCo (coverage gates per NFR-052), Surefire (unit) + Failsafe (integration, `*IT`), springdoc OpenAPI generation at build time for frontend type generation.
- Profiles: default (unit + integration, Ollama stubbed), `live-ai` (tests against local Ollama), `perf` (benchmarks).
