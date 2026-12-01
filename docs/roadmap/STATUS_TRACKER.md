# CodeMentor AI — Development Status Tracker

Last updated: 2026-12-01 (Phase 10 in progress) · Source of task definitions: [TASK_BACKLOG.md](TASK_BACKLOG.md) · Rules: [DEFINITION_OF_DONE.md](DEFINITION_OF_DONE.md)

**Update rule:** every task commit updates its row here (status, date, commit, notes). Gates are recorded only with the owner's explicit approval.

**Status legend:** ⬜ To do · 🔵 In progress · ✅ Done · ⏸ Blocked · ⏭ Skipped (conditional, with reason) · 🔁 Reopened

## 1. Phase summary

| Phase | Name | Tasks | Done | Status | Gate | Gate approved |
|---|---|---|---|---|---|---|
| P0 | Project preparation | 6 | 6 | ✅ Done | G0 | ✅ 2026-11-29 (owner approved roadmap and asked to start Phase 1) |
| P1 | Application foundation | 22 | 22 | ✅ Done | G1 | ✅ 2026-11-29 (owner asked to implement the next milestone) |
| P2 | Ollama integration | 16 | 16 | ✅ Implemented, awaiting review | G2a, G2 | Pending (owner proceeded to P3 without a recorded G2 decision) |
| P3 | Project import | 18 | 18 | ✅ Done | G3 | ✅ 2026-11-29 (owner: "approved, proceed to Phase 4") |
| P4 | Repository intelligence | 34 | 34 | ✅ Done (P4-33 not needed) | G4a, G4 | G4a ✅ 2026-11-29: GO (Tree-sitter, with the spike's 5 conditions); P4-33 fallback dropped · G4 ✅ 2026-11-30 (owner: "next") |
| P5 | Learning path | 14 | 13 | ✅ Done (P5-10 conditional, not built) | G5 | ✅ 2026-11-30 (lesson default → gemma3:4b) |
| P6 | Code Deep Dive | 18 | 18 | ✅ Done | G6 (v0.1.0-alpha) | ✅ 2026-11-30 (explanation/chat → gemma3:4b; ratings before v1.0; alpha tagged) |
| P7 | Lessons | 11 | 11 | ✅ Done | G7 | ✅ 2026-11-30 (expert checklist deferred to before v1.0) |
| P8 | Practice Lab | 17 | 16 | ✅ Done (P8-16 rater labels deferred to before v1.0) | G8 (v0.2.0-beta) | ✅ 2026-12-01 (quiz generation → gemma3:4b, verifier qwen2.5:7b; reviews and rater labels before v1.0; beta tagged) |
| P9 | Learning analytics | 11 | 10 | ✅ Done (P9-10 skipped: FR-157 declined) | G9 (v0.3.0-rc) | ✅ 2026-12-01 (FR-157 declined; partial ACs and human ratings before v1.0; rc tagged) |
| P10 | Hardening & release | 16 | 3 | 🔵 In progress | G10 (v1.0.0) | — |

**Overall:** 167 / 183 tasks done (P4-33 dropped as not needed; P5-10 and P9-10 skipped, FR-157 declined).

## 2. Pending owner decisions

| # | Decision | Needed by | Status |
|---|---|---|---|
| D1 | Approve roadmap + Phase 0 (gate G0) | Start of P1 | ✅ Approved 2026-11-29 |
| D7 | Gate G1: review Phase 1 (look & feel, CI, foundation) | Start of P2 | ✅ Treated as approved 2026-11-29 (owner: "implement the next approved milestone") |
| D8 | Gate G2: review Phase 2 (AI module, settings UI) | Start of P3 | Open (owner requested Phase 3 directly on 2026-11-29) |
| D9 | Gate G3: review Phase 3 (import, security report) | Start of P4 | ✅ Approved 2026-11-29 |
| D2 | FR-157 global learning navigation (sidebar Learning Paths / Lessons / Practice / Progress indexes) | P5-10 | ✅ Decided 2026-12-01 (G9): declined; P5-10 and P9-10 skipped |
| D3 | PRD open questions Q1–Q8 (pilot participants, UI language, Windows support, pass mark, pre/post test authoring, Phase 2 language, weak-area practice priority, progress export) | Before P8 (pilot) | Open |
| D4 | 8 GB laptop support (currently Phase 2) | P10 | Open |
| D5 | G2a: routing changes from the model evaluation: qwen3:4b fails structured output within budget and its first answer token is 15.5 s ([MODEL_EVALUATION.md](../MODEL_EVALUATION.md) run #1 proposals 1–4, incl. NFR-003 interpretation) | Before P6 | **Open, input ready** |
| D6 | G4a: Tree-sitter go / fallback | P4d | Not yet due |

## 3. Tasks

### Phase 0 — Project preparation

| ID | Task | Size | Status | Date | Commit | Notes |
|---|---|---|---|---|---|---|
| P0-01 | Repository bootstrap (README, `.gitignore`, remote `main`) | S | ✅ | 2026-11-29 | see git log | |
| P0-02 | Product docs: PRD, personas, stories, MVP scope | L | ✅ | 2026-11-29 | see git log | |
| P0-03 | Technical specs: architecture, design, AI engine, database, API | L | ✅ | 2026-11-29 | see git log | |
| P0-04 | `docs/DEVELOPMENT_STANDARDS.md`: Java/TS conventions, package layout per module, nami… | M | ✅ | 2026-11-29 | phase-1 commit | docs/DEVELOPMENT_STANDARDS.md + .editorconfig |
| P0-05 | `docs/SETUP.md`: prerequisite versions (Java 21, Node 24, pnpm, Docker, Ollama ≥ 0.40… | S | ✅ | 2026-11-29 | phase-1 commit | docs/SETUP.md (verified on owner's machine) |
| P0-06 | Roadmap, phase breakdown, backlog, DoD, status tracker | M | ✅ | 2026-11-29 | see git log | |

### Phase 1 — Application foundation

| ID | Task | Size | Status | Date | Commit | Notes |
|---|---|---|---|---|---|---|
| P1-01 | Backend skeleton: Maven wrapper, latest stable Spring Boot (pinned), Java 21, `com.co`… | S | ✅ | 2026-11-29 | phase-1 commit | Spring Boot 4.2.0, Java 21, Maven wrapper 3.10.2 |
| P1-02 | Build quality: Spotless, JaCoCo (gates configured but enforced from P3), Surefire/Fai… | S | ✅ | 2026-11-29 | phase-1 commit | Spotless (google-java-format 2.0.0), JaCoCo report (gates from P3), Surefire/Failsafe |
| P1-03 | Spring Modulith + platform modules (`shared`, `security`, `observability`, `jobs`, `w`… | M | ✅ | 2026-11-29 | phase-1 commit | Modules shared, security, observability, jobs. `workspace` moves to P3 with PathGuard (no empty module) |
| P1-04 | Typed configuration `codementor.*` (`@ConfigurationProperties` + validation). Profile… | S | ✅ | 2026-11-29 | phase-1 commit | CodeMentorPropertiesTest (fail-fast) |
| P1-05 | Error handling: Problem Details advice, `ErrorCode` catalogue enum, correlation-ID fi… | M | ✅ | 2026-11-29 | phase-1 commit | GlobalExceptionHandler, ErrorCode, CorrelationIdFilter, error_event |
| P1-06 | Logging: Logback console/JSON/file, MDC (correlationId, jobId), `MaskingConverter` ho… | S | ✅ | 2026-11-29 | phase-1 commit | Text logs + masking. JSON format deferred (optional) |
| P1-07 | Security baseline: loopback bind, Host allow-list filter, CORS, `X-CodeMentor-Client`… | M | ✅ | 2026-11-29 | phase-1 commit | SecurityIT (10 tests) |
| P1-08 | Health & info: Actuator (`health`, `info`, `metrics`), DB health, `GET /system/info` | S | ✅ | 2026-11-29 | phase-1 commit | PlatformIT |
| P1-09 | springdoc OpenAPI + build-time snapshot export (`backend/openapi.json`) + diff script | S | ✅ | 2026-11-29 | phase-1 commit | OpenApiSnapshotIT + backend/openapi.json |
| P1-10 | `docker-compose.yml`: pinned `pgvector/pgvector:pg17` digest on 127.0.0.1, init scrip… | S | ✅ | 2026-11-29 | phase-1 commit | pgvector image pinned by digest (PG 17.12, pgvector 0.8.7), non-superuser app role |
| P1-11 | Flyway `V001` platform, `V002` Modulith event publication, `V003` jobs. Startup asser… | M | ✅ | 2026-11-29 | phase-1 commit | V001 platform, V002 jobs (event publication → V021 in P3). Startup pgvector ≥ 0.8 check |
| P1-12 | Testcontainers base class (`AbstractIntegrationTest`, same image digest) + migration… | S | ✅ | 2026-11-29 | phase-1 commit | Singleton container shared across test classes |
| P1-13 | Jobs core: registry, executors, state machine, cancel tokens, SSE `/jobs/{id}/events`… | L | ✅ | 2026-11-29 | phase-1 commit | JobsIT (10 tests): SSE, cancel, failures, recovery, resume |
| P1-14 | Frontend skeleton: Next.js (pinned), TS strict, ESLint, Vitest + Testing Library + MS… | S | ✅ | 2026-11-29 | phase-1 commit | Next.js 16.4.6, React 19.3, TS strict, Vitest 5, MSW 3 |
| P1-15 | Design tokens: `globals.css` (dark default + light), Tailwind mapping, self-hosted In… | M | ✅ | 2026-11-29 | phase-1 commit | tokens.test.ts verifies all DESIGN_SYSTEM §2.1 pairs. Fonts vendored (OFL) |
| P1-16 | shadcn/ui primitives installed and themed. Button/Input/Badge variants and states | M | ✅ | 2026-11-29 | phase-1 commit | Button restyled to DS. 11 Radix primitives |
| P1-17 | App shell: sidebar (expanded / rail / drawer), top bar, breadcrumbs, theme toggle (no… | L | ✅ | 2026-11-29 | phase-1 commit | Unit + Playwright at 1280/1024/768. Focus-to-heading handles Cache Components' hidden routes |
| P1-18 | Common components: `EmptyState`, `ErrorState`, skeletons, `StatusBadge`, `ConfirmDial`… | M | ✅ | 2026-11-29 | phase-1 commit | + QueryState, PageHeader |
| P1-19 | API client: `openapi-typescript` generation, typed fetch (headers, correlation ID, Pr… | M | ✅ | 2026-11-29 | phase-1 commit | openapi-fetch client, ApiError, SSE parser |
| P1-20 | Backend connectivity: top-bar status + global "backend unreachable" banner with retry… | S | ✅ | 2026-11-29 | phase-1 commit | E23 banner with auto-retry |
| P1-21 | Dev-only component gallery `/__gallery` (excluded from prod build) + Playwright scree… | S | ✅ | 2026-11-29 | phase-1 commit | /dev/gallery (404 in prod). Axe + screenshots both themes |
| P1-22 | GitHub Actions: backend verify, frontend checks, OpenAPI diff + TS type check, gitlea… | M | ✅ | 2026-11-29 | phase-1 commit | .github/workflows/ci.yml (backend, frontend+e2e, gitleaks, audit). First run on push |

### Phase 2 — Ollama integration

| ID | Task | Size | Status | Date | Commit | Notes |
|---|---|---|---|---|---|---|
| P2-01 | Flyway `V010`: `ai_runtime_config` (+seed), `model_route` (+default routes), `model_p`… | S | ✅ | 2026-11-29 | phase-2 commit | V010 tables. Default rows inserted by the app, not migration seeds (MODEL_ROUTING §7.9, documented change) |
| P2-02 | `OllamaClient` read APIs: `/api/version`, `/api/tags`, `/api/show`, `/api/ps`. Timeou… | M | ✅ | 2026-11-29 | phase-2 commit | JDK HttpClient, timeouts per MR §7.7. Tested against a JDK HttpServer fake of the documented API instead of WireMock (no extra dependency) |
| P2-03 | `OllamaClient` chat: NDJSON streaming (content/thinking channels, stats), non-streami… | M | ✅ | 2026-11-29 | phase-2 commit | Always streams internally (TTFT + cancel); idle/total watchdog; thinking/content channels; `format` schema |
| P2-04 | `OllamaClient` embed + load/unload (`/api/generate` with `keep_alive`) | S | ✅ | 2026-11-29 | phase-2 commit | Embed (verified dim probe), load/unload via keep_alive |
| P2-05 | Connection management: status probe, circuit breaker, `GET /ai/status` | S | ✅ | 2026-11-29 | phase-2 commit | 10 s cache, 5/10/30 s backoff while down, fail-fast in the gateway; missing models report fallback availability |
| P2-06 | Model discovery: `model_profile` upsert, capabilities/thinking/context parsing, embed… | M | ✅ | 2026-11-29 | phase-2 commit | model_profile upsert per digest, thinking ALWAYS/OPTIONAL/NONE, KV-cache memory estimate, real embed dimension probe |
| P2-07 | `ModelRouter`: resolution, availability check, fallback (never for EMBEDDING), option… | M | ✅ | 2026-11-29 | phase-2 commit | Fallback disclosed (never for EMBEDDING), think only for OPTIONAL models, num_ctx clamp, thinking allowance; re-routes once if Ollama 404s a cached model |
| P2-08 | `GenerationGate` (priority queue + permits) + `GenerationRegistry` + `POST /generatio`… | M | ✅ | 2026-11-29 | phase-2 commit | Two-level priority gate + running registry + `POST /generations/{id}/cancel` (202/404); 503/5xx one retry after 2 s |
| P2-09 | Load policy + memory guard (`/api/ps`, CodeMentor-loaded tracking, unload before swit… | M | ✅ | 2026-11-29 | phase-2 commit | BALANCED/LOW_MEMORY unload our previous generation model, never other tools' models; memory-ceiling and CPU-offload warnings |
| P2-10 | `PromptTemplateRegistry` (JMustache, front-matter, versions) + `StructuredOutputRunne`… | M | ✅ | 2026-11-29 | phase-2 commit | JMustache, front matter, strict variables; fenced/`<think>` stripping, one repair; fail-fast when reasoning exhausts the budget |
| P2-11 | Settings APIs: `/ai/connection` (+test), `/ai/routing` (bulk + per task), `/ai/runtim`… | M | ✅ | 2026-11-29 | phase-2 commit | All API §10 endpoints, If-Match versions (412), 409 non-loopback confirmation, 422 install/compat, REINDEX_REQUIRED + EmbeddingModelChanged event, MEMORY_CEILING_EXCEEDED |
| P2-12 | Health check service: sequential probes, unload after, `POST /ai/health-check` | S | ✅ | 2026-11-29 | phase-2 commit | Sequential, one probe per distinct model, unloads probed models (verified live: 9 tasks in 8.9 s, nothing left loaded) |
| P2-13 | Live verification (`-Plive-ai`): error body format, mid-stream error, disconnect stop… | M | ✅ | 2026-11-29 | phase-2 commit | `-Plive-ai` OllamaLiveAiIT 5/5: error body JSON, disconnect stops generation (contingency not needed), qwen3 think:false leaks reasoning into content |
| P2-14 | Model evaluation run #1 (DS-PERF): load/TTFT/tokens/s, thinking overhead, resident me… | M | ✅ | 2026-11-29 | phase-2 commit | docs/MODEL_EVALUATION.md run #1. Routing proposals await owner review (G2a, D5); defaults unchanged |
| P2-15 | AI Settings UI (S9): connection, installed models, routing table, resources, loaded m… | L | ✅ | 2026-11-29 | phase-2 commit | Settings › AI & models, all sections + states (E5, E6), component tests, Playwright axe at 3 viewports, live check against real Ollama |
| P2-16 | Global AI status pill + popover, degraded-mode hook (`useAiAvailability`), Privacy pa… | M | ✅ | 2026-11-29 | phase-2 commit | Top-bar pill + popover, non-loopback banner, useAiAvailability, Privacy & data page, dashboard AI status card |

### Phase 3 — Project import

| ID | Task | Size | Status | Date | Commit | Notes |
|---|---|---|---|---|---|---|
| P3-01 | Flyway `V020`: `project`, `project_language`, `project_file`, `processing_diagnostic` | S | ✅ | 2026-11-29 | phase-3 commit | V020 + error_hint. Deviations: job FK SET NULL, archive hash nullable for GitHub (SEC §16) |
| P3-02 | `workspace`: data dir layout (0700), `PathGuard` | M | ✅ | 2026-11-29 | phase-3 commit | workspace module: data dir/projects 0700, PathRules, PathGuard (fs + inventory). PathGuardTest; 93.5 % lines |
| P3-03 | `security`: `SecretScanner`, `SecretMasker`, filename rules. Plug patterns into log m… | M | ✅ | 2026-11-29 | phase-3 commit | SecretScanner + masking; Google/Stripe/JWT added to log masking. 41-case corpus |
| P3-04 | `SafeZipExtractor` + adversarial fixtures (slip, absolute, drive, symlink, hardlink,… | L | ✅ | 2026-11-29 | phase-3 commit | SafeZipExtractor (Commons Compress): 30 adversarial cases, no residue; 93.3 % lines |
| P3-05 | ZIP intake: streamed multipart, signature check, SHA-256, limits. `POST /imports/zip`… | M | ✅ | 2026-11-29 | phase-3 commit | POST /imports/zip (disk-buffered multipart, signature, SHA-256, 413/415), GET /imports/duplicates |
| P3-06 | `GithubUrlValidator` + SSRF corpus | S | ✅ | 2026-11-29 | phase-3 commit | GithubUrlValidator: 28-payload SSRF corpus, zero network calls asserted in IT |
| P3-07 | GitHub client: resolve ref→SHA, zipball streaming with redirect allow-list, limits, e… | M | ✅ | 2026-11-29 | phase-3 commit | GitHub resolve/import, manual redirects to codeload only, rate-limit/404 mapping. FakeGithub IT + real import (octocat/Hello-World) |
| P3-08 | Inventory & filtering: walk (`NOFOLLOW_LINKS`), DIR rows, default ignores, `.gitignor`… | M | ✅ | 2026-11-29 | phase-3 commit | FileInventory: NOFOLLOW walk, DIR rows, configurable default ignores, .gitignore (JGit parse only), binary/encoding, language + role |
| P3-09 | Scan stage: sensitive flags, masked ranges, counters, diagnostics | S | ✅ | 2026-11-29 | phase-3 commit | Sensitive flags, masked ranges, counters, diagnostics |
| P3-10 | Import pipeline: `IMPORT_PIPELINE` stages EXTRACTING → SCANNING (temporary terminal ``… | M | ✅ | 2026-11-29 | phase-3 commit | IMPORT_PIPELINE: EXTRACTING → SCANNING → READY (temporary until P4); cleanup on failure/cancel; ProjectSourceReady |
| P3-11 | Projects API: list/get/patch/opened/delete (`confirmName`), workspace deletion listen… | M | ✅ | 2026-11-29 | phase-3 commit | Projects API (list/sort/get/patch/opened/typed delete); ProjectDeleting cancels jobs; workspace deleted after commit |
| P3-12 | Files API: lazy tree, content (masked, sensitive → null, ETag), metadata (pre-analysi… | M | ✅ | 2026-11-29 | phase-3 commit | Files API: lazy tree, guarded masked content (ETag/304), metadata subset, index |
| P3-13 | Import UI (S2): ZIP/GitHub tabs, dropzone, client SHA-256 + duplicate warning, upload… | L | ✅ | 2026-11-29 | phase-3 commit | Import UI: ZIP/GitHub tabs, dropzone, client SHA-256 duplicate warning, XHR progress + cancel, per-code errors, privacy card |
| P3-14 | Processing view + jobs indicator: `JobProgress` with SSE + polling fallback, stage st… | M | ✅ | 2026-11-29 | phase-3 commit | Processing view: SSE with polling fallback, stage stepper, notes, cancel, failure titles + hints |
| P3-15 | My Projects (S1a): list, status badges, rename, delete dialog (typed confirmation) | M | ✅ | 2026-11-29 | phase-3 commit | My Projects: list, sort, status, rename, typed-name delete, E1 |
| P3-16 | `FileTree` component (ARIA tree, lazy, flags) + minimal project Files page (plain tex… | M | ✅ | 2026-11-29 | phase-3 commit | Flat ARIA FileTree (lazy, keyboard), plain-text viewer, sensitive/binary/too-large notices |
| P3-17 | E2E smoke: import fixture ZIP → files visible. Malicious ZIP → clear error | S | ✅ | 2026-11-29 | phase-3 commit | Playwright: mocked import/projects specs (3 viewports, axe) + live e2e: real ZIP import → files, zip-slip → clear error |
| P3-18 | Security test report (ZIP, PathGuard, SSRF, secrets) + docs/status update → gate G3 | S | ✅ | 2026-11-29 | phase-3 commit | docs/qa/SECURITY_TEST_REPORT.md §4, SEC §16. JaCoCo gate ≥ 90 % on security classes (all met), 90.2 % overall |

### Phase 4 — Repository intelligence

| ID | Task | Size | Status | Date | Commit | Notes |
|---|---|---|---|---|---|---|
| P4-01 | Flyway `V030`: analysis tables (technology*, external_dependency, symbol, symbol_rela… | M | ✅ | 2026-11-29 | phase-4a commit | V030 analysis tables (+ symbol.declared_type, param_count; project_file.module_node_id) |
| P4-02 | `codeintel`: `LanguageAnalyzer` SPI, `FileAnalysis` model, registry, per-file timeout… | S | ✅ | 2026-11-29 | phase-4a commit | codeintel: LanguageAnalyzer SPI, FileAnalysis model, Analyzers registry (5 s timeout, size cap, cores/2 pool) → diagnostic, never exception |
| P4-03 | Java analyzer (JavaParser): types, members, imports, annotations, modifiers, Javadoc,… | L | ✅ | 2026-11-29 | phase-4a commit | JavaAnalyzer (JavaParser 3.28.2): types incl. records/nested/generics/enums, members, imports, annotations, Javadoc, lines |
| P4-04 | Java framework extractors: stereotypes, routes, injection, beans, JPA, Spring Data, L… | L | ✅ | 2026-11-29 | phase-4a commit | Stereotypes, routes (same-file constants, else <dynamic>), injection, @Bean, JPA relations, Spring Data, Lombok synthetics |
| P4-05 | Java references: calls (scope text, arity), instantiations, type uses | M | ✅ | 2026-11-29 | phase-4a commit | Calls with receiver-type hints (declared types only; var/chains unresolved), instantiations, type uses |
| P4-06 | ANALYZING stage: parallel parse, `file_analysis_cache`, batch persist, parse_status,… | L | ✅ | 2026-11-29 | phase-4a commit | ANALYZING JobStage: parallel parse, file_analysis_cache, one-transaction persist, parse_status, diagnostics, ProjectAnalyzed. Pipeline now JobStage SPI (architecture change, documented) |
| P4-07 | Java import + inheritance resolution | M | ✅ | 2026-11-29 | phase-4a commit | Imports (single/on-demand/static/same package/nested), inheritance, external FQNs |
| P4-08 | Java call resolution with confidence (EXACT / NAME_MATCH / AMBIGUOUS / UNRESOLVED) | L | ✅ | 2026-11-29 | phase-4a commit | Call resolution EXACT/NAME_MATCH/AMBIGUOUS(candidates)/UNRESOLVED; ResolverAndFactsTest |
| P4-09 | Technology detection (Maven/Gradle/package.json/config) + external dependencies + evi… | M | ✅ | 2026-11-29 | phase-4a commit | TechnologyDetector: pom (XXE-safe), Gradle (regex), package.json; evidence file+line; external_dependency |
| P4-10 | Entry points + routes persistence. File roles finalised | S | ✅ | 2026-11-29 | phase-4a commit | Routes + entry points (main, @SpringBootApplication) persisted |
| P4-11 | Module graph, metrics (fan-in/out, centrality), layers, complexity indicators | M | ✅ | 2026-11-29 | phase-4a commit | Module graph (collapse depth 3 under common root), layers, fan-in/out, PageRank centrality, complexity per method |
| P4-12 | Fixture `spring-petshop` + golden files + determinism test | M | ✅ | 2026-11-29 | phase-4a commit | spring-petshop fixture (25 files) + 8 reviewed golden files; determinism + cache-hit test |
| P4-13 | Code-intelligence APIs: outline, symbols, symbol detail, relations, definition | M | ✅ | 2026-11-29 | phase-4a commit | Code-intel API: outline, symbols (search/kind/role/path), detail, relations (direction/kind/minConfidence), definition |
| P4-14 | Flyway `V040`: index_version, file_index_state, chunk (generated tsvectors), chunk_em… | M | ✅ | 2026-11-29 | phase-4b commit | V040 (model/dim nullable until embedding; READY check). EXPLAIN test: HNSW form uses ix_ce_hnsw_1024, exact form doesn't, FTS uses GIN |
| P4-15 | Chunker: symbol-based units, statement-boundary splitting, class headers, doc/config/… | L | ✅ | 2026-11-29 | phase-4b commit | Chunker (chunker-1): small types whole (member names in weight A), class header + methods, statement-boundary split (3-line overlap), Markdown by heading, config, 60/10 windows. ChunkerTest; no chunk from sensitive files (SearchIT) |
| P4-16 | FTS fields (identifier splitter) + keyword search repository | M | ✅ | 2026-11-29 | phase-4b commit | IdentifierSplitter + weighted FTS (A 1.0 / B 0.4 / C 0.2 / D 0.05), OR query plus joined-word terms, stemmed prose for docs. AC-INT-05 ('pets of' finds petsOf) |
| P4-17 | Index version lifecycle + INDEXING stage (chunks before embeddings), atomic swap, STA… | M | ✅ | 2026-11-29 | phase-4b commit | INDEXING stage (order 40, also REANALYZE); BUILDING version searchable by keyword; atomic swap; obsolete versions deleted; STALE on EmbeddingModelChanged |
| P4-18 | Embedding pipeline: batches, cache (digest-aware), adaptive batch size, resume, cance… | L | ✅ | 2026-11-29 | phase-4b commit | REINDEX job: batches 32→16→8 on timeout, digest-aware cache, yields to interactive, resumable, AI retry/backoff. EmbeddingJobTest + SearchIT (cache reuse, Ollama down) |
| P4-19 | Vector search: exact (≤ 20k) vs HNSW iterative scan, dimension-aware query builder | M | ✅ | 2026-11-29 | phase-4b commit | Exact (uncast) up to 20k embedded chunks, else HNSW cast form with SET LOCAL iterative scan; dimension from the version; similarity floor (0.40 default, tune in P4-21). Project isolation (AC-INT-07) |
| P4-20 | Hybrid retrieval (RRF SQL, symbol hits, filters) + `POST /search` + `POST /analysis`,… | M | ✅ | 2026-11-29 | phase-4b commit | RRF in SQL (keyword 1.0 / semantic 1.0 / symbol 1.5, k=60), filters inside each CTE, snippets + highlights, KEYWORD_ONLY fallback; POST /search, POST /analysis, GET /analysis/status |
| P4-21 | Retrieval evaluation suite (stub in CI + live) for `spring-petshop`. Tune weights → ``… | M | ✅ | 2026-11-29 | phase-4b commit | Query set (30, YAML) + RetrievalEvalIT (stub baseline enforced each build) + RetrievalLiveAiIT. Live bge-m3: HYBRID recall@10 0.983, MRR 0.876 (target 0.80 met); ablations in MODEL_EVALUATION Run #2; defaults kept |
| P4-22 | Search UI (S5a): query, modes, filters, results, preview (simple code viewer until Mo… | M | ✅ | 2026-11-29 | phase-4b UI commit | Search page (/projects/{id}/search): query + modes (toggle) + 4 filters in the URL, listbox results with highlights and match badges, ↑/↓ / Enter / ⌘Enter, Load more, preview with range → Files (?path&from&to). States E4/E11/E12/E16/E26/not-ready. 11 component tests + e2e at 3 viewports (axe) + live e2e search |
| P4-23 | Related symbols endpoint (structural first, then similar code) | S | ✅ | 2026-11-29 | phase-4b commit | GET /symbols/{id}/related: structural (EXACT/NAME_MATCH by kind priority) then SIMILAR_CODE (own or enclosing chunk) |
| P4-24 | Overview APIs: overview, technologies, structure, modules (+files), entry points, rou… | M | ✅ | 2026-11-29 | phase-4c commit | OverviewFacts API (analysis) + endpoints: technologies, structure, modules (+files), entry-points, routes, dependencies, complexity, diagnostics; GET /overview aggregate (indexing). OverviewIT (6) on petshop goldens (AC-OV-01) |
| P4-25 | Overview UI (S3): facts panels, React Flow module graph + layers toggle, analysis sta… | L | ✅ | 2026-11-29 | phase-4c commit | Overview page /projects/{id}: header + actions, technologies with evidence popovers → Files range, languages, React Flow module graph (@xyflow/react 13, dynamic) + accessible Layers view, module files drawer (AC-OV-02), where to start, structure, analysis status (re-index/re-analyze), complexity. 7 component tests + e2e at 3 viewports (axe) + live e2e. Learning/AI summary panels deferred to P5/P6 (no placeholders) |
| P4-26 | Performance benchmark NFR-001 on generated Java fixtures → `docs/PERFORMANCE.md` | S | ✅ | 2026-11-29 | phase-4c commit | ImportPerformanceIT (-Pperf) on generated 1 000/2 000-file Spring projects: import 2.8 s, 2 000-file analysis 2.2 s, tree/content p95 ≤ 8 ms, keyword p95 ≤ 34 ms → docs/PERFORMANCE.md (caveats: small generated files) |
| P4-27 | Project status integration: header stepper, PARTIAL state, resume indexing action | S | ✅ | 2026-11-29 | phase-4c commit | Overview stage stepper for running jobs (E2/E3), PARTIAL/E16 warning + Resume indexing; import progress shows 4 stages and keeps the project when stopped during Analyze/Index |
| P4-28 | Tree-sitter spike (macOS arm64 native + linux/arm64 + linux/amd64 containers, through… | M | ✅ | 2026-11-29 | spike commit | Spike done: GO recommended with 5 conditions (pre-extracted natives + -Dtree-sitter-lib, single adapter, progress-callback timeouts + close trees, glibc image, pinned/audited natives). macOS arm64 / linux arm64 / linux amd64 all pass; 222–278 files/s per thread; 10k soak flat. Report docs/spikes/TREE_SITTER_SPIKE.md. **G4a = GO (owner, 2026-11-29)** |
| P4-29 | JS/TS analyzer core (queries): modules, ESM/CJS imports/exports, classes, functions,… | L | ✅ | 2026-11-30 | phase-4d commit | JsTsAnalyzer (jsts-1) on Tree-sitter via one adapter (TreeSitterParser: deadline callback, tree copied then closed): modules, ESM/CJS imports + exports, classes, functions, components, hooks, TS types, JSX, calls, complexity. JsTsAnalyzerTest (JS, TS, TSX) |
| P4-30 | JS/TS framework extractors: Express, Next.js App/Pages routes, NestJS, hooks/JSX | M | ✅ | 2026-11-30 | phase-4d commit | Express (instances incl. inside functions, port-style listen, imported/dotted handlers, mount prefixes), Next.js App/Pages file routes (only with Next.js detected), NestJS decorators + constructor INJECTS, React components/hooks |
| P4-31 | JS/TS import resolution (relative, index, tsconfig paths/extends, workspaces) + call… | L | ✅ | 2026-11-30 | phase-4d commit | JsResolver: relative (ext order, index, .js→.ts), tsconfig/jsconfig paths + baseUrl + extends (JSON with comments), npm/pnpm workspaces, externals with package; call rules EXACT/NAME_MATCH/UNRESOLVED; re-export chains. JsResolverTest incl. AC-INT-03 |
| P4-32 | Fixtures `express-todo`, `next-blog`, `nest-shop`, `mixed-monorepo` + goldens | M | ✅ | 2026-11-30 | phase-4d commit | Fixtures express-todo, next-blog, nest-shop, mixed-monorepo + reviewed goldens (AnalysisGoldenIT ×5, determinism + cache); JS module graph from imports; spring-petshop goldens unchanged |
| P4-33 | Conditional (only if G4a = fallback): TS compiler-API extractor worker behind `Langua`… | L | ➖ | 2026-11-29 | — | Not needed: G4a = GO (Tree-sitter). Conditional task dropped by the owner's decision |
| P4-34 | Retrieval evaluation for JS/TS fixtures + chunker coverage for TS/TSX | S | ✅ | 2026-11-30 | phase-4d commit | Chunker: FUNCTION/COMPONENT/TYPE + MODULE_CODE for JS/TS; query sets next-blog (15) + express-todo (12): stub baselines enforced; live bge-m3 HYBRID recall@10 0.933 / 1.000 |

### Phase 5 — Learning path

| ID | Task | Size | Status | Date | Commit | Notes |
|---|---|---|---|---|---|---|
| P5-01 | Flyway `V060` (path part): learner_profile/familiarity, concept_candidate(+anchor), l… | M | ✅ | 2026-11-30 | phase-5a commit | V060 (learner_profile/familiarity, concept_candidate(+anchor), learning_path with partial unique ACTIVE, module, topic, topic_concept, topic_prerequisite + same-path trigger, topic_anchor) + V061 topic_progress |
| P5-02 | `grounding` module: `ContextAssembler` (facts, evidence blocks, escaping, budgets), ``… | L | ✅ | 2026-11-30 | phase-5a commit | grounding module: PromptText (block escaping, control tokens, injection heuristic), EvidenceBlock (real line numbers, masked text, sensitive fail-closed), TokenBudget, priority packing, AnchorValidator. GroundingTest |
| P5-03 | Concept catalogue (YAML) + `ConceptRule` engine + candidates/anchors (Java rules. JS/… | M | ✅ | 2026-11-30 | phase-5a commit | concepts/catalogue.yaml (concepts-1: 29 rules Java + JS/TS + foundational) + CandidateBuilder (deterministic, ≤5 ranked anchors A1…). Fixture candidates verified for spring-petshop, next-blog, express-todo |
| P5-04 | Learner profile API + onboarding form UI | M | ✅ | 2026-11-30 | phase-5b commit | GET/PUT learner-profile (defaults, upsert, focus-path sanitising) + onboarding form (level radio cards, familiarity per detected technology, goal chips, focus folders); a11y via axe in unit + e2e |
| P5-05 | Templates `path.outline`, `module.topics` + schemas | S | ✅ | 2026-11-30 | phase-5a commit | prompts path.outline/v1, module.topics/v1 + schemas path-outline / module-topics. LearningTemplatesTest |
| P5-06 | `GENERATE_PATH` job: outline + per-module calls, semantic validation, DAG repair, cla… | L | ✅ | 2026-11-30 | phase-5a commit | GENERATE_PATH job + PathPlanner (validation, deterministic repair, DAG repair, clamps, personalisation, Foundations module) + anchor validation + atomic activate/archive. PathPlannerTest + LearningIT (AC-LP-01…04, 07, NFR-013) |
| P5-07 | Learning path APIs: paths, active, modules, topics, topic detail | M | ✅ | 2026-11-30 | phase-5a commit | Path APIs: list, active, path, modules, module, topics (filters), topic detail with prerequisites/requiredBy/anchors (re-linked by name), recommended next |
| P5-08 | Topic progress minimal: `PUT /topics/{id}/progress`, status in topic responses | S | ✅ | 2026-11-30 | phase-5a commit | PUT /topics/{id}/progress upsert (no duplicate rows), status in topic responses; archived paths read-only. Lives in learning until the progress module exists (acyclic deps) |
| P5-09 | Learning Map UI (S4): lanes, nodes, prerequisite highlighting, details panel, recomme… | L | ✅ | 2026-11-30 | phase-5b commit | Learn page /projects/{id}/learn: module lanes, topic nodes (status, difficulty, optional, recommended, advisory lock), prerequisite highlight on hover/focus, details panel (objectives, requires, In your code → Files range, Mark complete/Skip/Reset with Undo), Map | List (list default below lg) |
| P5-10 | Conditional (FR-157 approved): global `/learning-paths` index | S | ⏭ | 2026-12-01 | — | Skipped: FR-157 declined at G9 (D2) |
| P5-11 | Path history (archived, read-only) UI | S | ✅ | 2026-11-30 | phase-5b commit | Path history menu + archived path view (read-only, E25 banner, Go to active path) |
| P5-12 | Path generation progress + failure/retry UI | S | ✅ | 2026-11-30 | phase-5b commit | Generation progress (stages Concepts → Outline → Topics → Validating, cancel), failure alert with reason/hint and Try again; resumes a running generation after reload |
| P5-13 | Prompt/validation hardening from stub adversarial cases (invalid anchors, cycles, sch… | S | ✅ | 2026-11-30 | phase-5b commit | Adversarial cases: invented concepts/outline, duplicates, invalid anchors (incl. src/FakeService.java), cycles, forward refs, weak objectives, schema failure (no partial path), injection text escaped (PathPlannerTest, LearningIT, GroundingTest) |
| P5-14 | Live evaluation: paths for fixtures, validation stats, latency → gate G5 | M | ✅ | 2026-11-30 | phase-5b commit | Live eval (MODEL_EVALUATION Run #4): qwen3:4b fails 3/3 (reasoning exhausts budget); gemma3:4b 3/3, module.topics v2 cut repairs 56→26; default changed to gemma3:4b at G5 (V062) |

### Phase 6 — Code Deep Dive

| ID | Task | Size | Status | Date | Commit | Notes |
|---|---|---|---|---|---|---|
| P6-01 | Flyway `V050`: explanation, chat_message | S | ✅ | 2026-11-30 | p6 commit 1 | V063 (planned V050; out-of-order=false): explanation (cache key unique, 90-day prune index), chat_message; ExplanationSchemaIT |
| P6-02 | `CitationParser`/`CitationValidator` + streaming citation filter | M | ✅ | 2026-11-30 | p6 commit 1 | grounding.CitationValidator: [E#], [E#:a-b], [path:a-b], lists; canonical {{cite:fileId:a-b}}; strips model-written markers; incremental Stream filter (char-by-char = whole); 9 adversarial tests |
| P6-03 | Context recipes for SYMBOL/RANGE/FILE/CONCEPT targets | M | ✅ | 2026-11-30 | p6 commit 2 | ContextRecipes (SYMBOL/RANGE/FILE/CONCEPT): P0 target truncated at a line, P1 facts + enclosing header, P2 EXACT/NAME_MATCH neighbours (callees first), P3 retrieval; E1… renumbered; FILE_SENSITIVE, 400-line limit. New facades CodeFacts.symbol/relations/fileSymbols/enclosing/fileLinks and indexing.Retrieval (+ evidence strength). ContextRecipesIT, EvidenceStrengthTest |
| P6-04 | Templates `explanation.*`, `chat.answer`, `chat.rewrite_query`, `overview.narrative`… | M | ✅ | 2026-11-30 | p6 commit 2 | Templates explanation.symbol/range/file/concept, chat.answer, chat.rewrite_query (+ chat-rewrite schema), overview.narrative; render, budget-overhead and reviewed snapshot tests (ExplanationTemplatesTest) |
| P6-05 | Explanation service + SSE endpoint, cache, limited evidence, section validation | L | ✅ | 2026-11-30 | p6 commit 3 | POST /projects/{id}/explanations (SSE queue/meta/thinking/delta/done/error, heartbeat), cache (latest per target+depth, stale flag on sha/model/prompt change, regenerate upserts), citation-filtered deltas + full re-validation, section validation (OK/INCOMPLETE/STOPPED), GET /explanations/{id}; GenerationStreams reusable; ExplanationIT (5), ExplanationSectionsTest |
| P6-06 | Cancellation wiring (endpoint + disconnect), using the P2-13 result | S | ✅ | 2026-11-30 | p6 commit 3 | Existing POST /generations/{id}/cancel + client disconnect → ai.cancel; partial answer stored with stopped=true; AC-DD-06 test: stream ends ≤ 2 s after Stop |
| P6-07 | Tutor chat service (query rewrite, history window) + endpoints | M | ✅ | 2026-11-30 | p6 commit 4 | Chat: GET (cursor) / POST (SSE) / DELETE ?confirm=true; history window 6; follow-ups rewritten via chat.rewrite_query (QUICK_TASK JSON) with fallback to the raw message; pointed-at code as P0; limited evidence (AC-DD-04); learner text escaped. topicId context deferred to P6-16. ChatIT (5) |
| P6-08 | Overview narrative endpoint + Overview card | S | ✅ | 2026-11-30 | p6 commit 5 | POST/GET /overview/narrative + Overview “AI summary” card (generate, citations → Code, Regenerate, AI-unavailable message with Settings link; AC-OV-03/04) |
| P6-09 | Concept quick-explain endpoint | S | ✅ | 2026-11-30 | p6 commit 4 | POST /concepts/explain → short grounded answer (new template concept.quick, QUICK_TASK), validated citations; topicId null until P6-16 |
| P6-10 | Monaco `CodeViewer`: themes, read-only, decorations (masked/cited/selection/diagnosti… | M | ✅ | 2026-11-30 | p6 commit 5 | CodeViewer: monaco-editor bundled locally (core API + selected features + Monarch tokenizers; no CDN, verified no external requests in e2e), DESIGN_SYSTEM themes, decorations (target/cited/hovered/masked), code lenses, read-only |
| P6-11 | Workspace layout: resizable panes, tabs, breadcrumb, URL state, responsive segments | L | ✅ | 2026-11-30 | p6 commit 5 | /projects/{id}/code: resizable explorer/editor/Deep Dive panes (react-resizable-panels, layout persisted, SSR-safe), editor tabs, breadcrumb, status bar, URL state path/line/end/symbol/panel, segments below lg; /files redirects (from/to → line/end) |
| P6-12 | Explorer integration: FileTree + outline + go-to-definition | M | ✅ | 2026-11-30 | p6 commit 5 | FileTree + Outline (→ symbol target) + Ctrl/Cmd-click go-to-definition (GET /definition, notice when none) |
| P6-13 | Target selection: selection toolbar, code lenses, context menu | M | ✅ | 2026-11-30 | p6 commit 5 | Selection toolbar (Explain selection / Ask about this / Copy reference, 400-line message), ✦ Explain code lenses, editor context menu (Explain this symbol / selection, Show relations, Find references in search) |
| P6-14 | Deep Dive Explain tab: streaming view, sections, citation chips, sources, related cod… | L | ✅ | 2026-11-30 | p6 commit 5 | Explain tab: depth (default = learner level), ⌘↵, queued/thinking/streaming/done/stopped/incomplete/error states, sanitised AiMarkdown with citation chips (hover highlights, click reveals), related code with confidence, sources, limited-evidence + stale banners, Ask follow-up / Regenerate / Copy |
| P6-15 | Chat tab + Tutor page (S5b) + Info tab (deterministic facts) | M | ✅ | 2026-11-30 | p6 commit 5 | Chat tab + Tutor page (S5b) on a shared ChatThread (history, streaming, context chip, Stop, Clear with confirm, limited-evidence banners) + Info tab (signature, annotations, modifiers, roles, routes, relations grouped with confidence) |
| P6-16 | Learning links: concept chips → topic, "Find in learning path", return-path pill | S | ✅ | 2026-11-30 | p6 commit 5 | GET /learning-paths/active/topics/lookup (anchor file/symbol, concept key/label, title); Explain shows “In your learning path” links → /learn?topic=&from=; Learn opens the topic and shows a ← Back to code pill (only for this project's code URLs) |
| P6-17 | Grounding evaluation (DS-EXP, DS-CIT) + manual quality review | M | ✅ | 2026-11-30 | p6 commit 8 | MODEL_EVALUATION Run #5 (displayed citation validity 1.00; gemma3:4b raw 0.89, coverage 1.00, 22/22). G6: routing → gemma3:4b for EXPLANATION/TUTOR_CHAT (V064). Human ratings deferred by the owner to before v1.0 (docs/qa/G6_REVIEW_SHEET.md) |
| P6-18 | E2E journeys (explore → explain → citation → stop. Sensitive file) + docs → gate G6,… | M | ✅ | 2026-11-30 | p6 commit 7 | Journeys 4 (mocked + live: real model, Stop → stopped in 59–120 ms, citation click), 5 (sensitive file), 10 (Ollama down) at 3 viewports; live smoke 8/8 twice on a production build; release notes draft docs/releases/v0.1.0-alpha.md (tag after G6) |

### Phase 7 — Lessons

| ID | Task | Size | Status | Date | Commit | Notes |
|---|---|---|---|---|---|---|
| P7-01 | Flyway `V060b`: lesson, lesson_reference | S | ✅ | 2026-11-30 | p7 commit 1 | V065 (planned V060b): lesson (one READY per topic: partial unique), lesson_reference |
| P7-02 | `ExcerptRenderer` + lesson section parser + validation rules | M | ✅ | 2026-11-30 | p7 commit 1 | CitationValidator excerpt mode ({{excerpt:E#:a-b}} → verbatim masked lines, fence longer than any backtick run, + citation) + LessonSections parser (lenient headings/synonyms, Q/A checks, word count) |
| P7-03 | Templates `lesson.generate`, `lesson-addon` schema | S | ✅ | 2026-11-30 | p7 commit 1 | lesson.generate v1 (excerpt syntax passed as a variable: Mustache), lesson.addon + lesson-addon schema; render/schema tests |
| P7-04 | Lesson service: streamed generation, versioning (keep old), add-ons, references, view… | L | ✅ | 2026-11-30 | p7 commit 1 | LessonService: anchor evidence (P0) + neighbours + retrieval; streamed with in-stream citations/excerpts; required sections / ≥1 excerpt / anchor grounding → one non-streamed regeneration, else INVALID_OUTPUT and the previous lesson stays; add-ons fill optional parts; versions (SUPERSEDED after success, keep 3); references; learning.Topics facade + LessonStates SPI (no cycle) |
| P7-05 | Prefetch next lesson (background, idle-only, cancellable) | S | ✅ | 2026-11-30 | p7 commit 1 | LessonPrefetch job (GENERATE_LESSON_PREFETCH) on LessonReady when the setting is on; background priority; cancels itself as soon as an interactive request waits (LessonIT: explanation served < 5 s, prefetch stopped, no partial lesson) |
| P7-06 | Lesson APIs: get, project list, recent | S | ✅ | 2026-11-30 | p7 commit 1 | GET/POST /topics/{id}/lesson (SSE; replay when READY), viewed (→ IN_PROGRESS), complete (→ COMPLETED), GET /projects/{id}/lessons; PATH_ARCHIVED, LESSON_NOT_GENERATED |
| P7-07 | Lesson UI (S6): reading layout, sections, excerpts, knowledge checks, right rail, foo… | L | ✅ | 2026-11-30 | p7 commit 2 | Lesson page /projects/{id}/learn/topics/{topicId}: header + AI label, objectives, prerequisite chips (review first?), streamed/saved lesson with verbatim code and citation chips, Check yourself (reveal), right rail (on this page, sources, Ask the tutor, Regenerate, Simpler/Deeper), sticky Topic navigation (prev/next, Mark complete); states: generating (auto, cancel), regenerating (old lesson stays + banner), failed (alert, old kept), AI unavailable (anchors shown); unit (6) + e2e (3 viewports, axe) |
| P7-08 | Topic progress integration: auto IN_PROGRESS/COMPLETED, undo toasts, map updates | S | ✅ | 2026-11-30 | p7 commit 2 | Opening a lesson → viewed (NOT_STARTED → IN_PROGRESS); Mark complete with Undo (restores the previous status); map/lesson list/topic invalidated; topic details panel opens the lesson |
| P7-09 | Project lessons list. Conditional global `/lessons` index (FR-157) | S | ✅ | 2026-11-30 | p7 commit 2 | Learning Map 'Lessons' view: topics in path order with lesson state (ready + version / generating / failed / none) and topic status. Global /lessons and /projects/{id}/lessons routes are FR-157 [Proposal]: not built |
| P7-10 | Adversarial stub tests (invalid excerpts, failure keeps old version) | S | ✅ | 2026-11-30 | p7 commit 1 | LessonIT: failure keeps the old version (READY/FAILED), no-excerpt lesson regenerated once (SUPERSEDED/FAILED/READY), invalid excerpts removed (CitationValidatorTest) |
| P7-11 | Live evaluation DS-LES → gate G7 | M | ✅ | 2026-11-30 | p7 commit 3 | MODEL_EVALUATION Run #6: 14/14 lessons OK, all 8 parts, excerpts 14/14, raw citation validity 0.97, displayed 1.00, median 5.6 s / 35.4 s; topic-title leak found and fixed (module.topics v3 + groundedTitle guard, verified live). Expert checklist pending (docs/qa/G7_REVIEW_SHEET.md) |

### Phase 8 — Practice Lab

| ID | Task | Size | Status | Date | Commit | Notes |
|---|---|---|---|---|---|---|
| P8-01 | Flyway `V070`: quiz, quiz_question(+concept, reference), quiz_attempt, quiz_answer, a… | M | ✅ | 2026-11-30 | p8 commit 1 | V066 (planned V070): quiz, quiz_question (+concept, reference), quiz_attempt (one IN_PROGRESS per quiz/learner), quiz_answer (upsert key), answer_evaluation; AssessmentSchemaIT |
| P8-02 | Mutation operators (Java first. JS/TS/React/Express after P4d) | M | ✅ | 2026-11-30 | p8 commit 1 | codeintel.Mutations: Java via JavaParser (REMOVE_ANNOTATION allow-list, NEGATE_CONDITION, BOUNDARY_SHIFT, EQUALS_TO_IDENTITY, REMOVE_NULL_CHECK) and JS/TS/React/Express via Tree-sitter (REMOVE_AWAIT, STRICT_TO_LOOSE_EQUALITY, REMOVE_NEXT_CALL, REMOVE_EFFECT_DEPENDENCY, MUTATE_STATE_DIRECTLY); single-line, exact before/after; MutationsTest |
| P8-03 | Templates `quiz.generate`, `quiz.verify` + schemas | S | ✅ | 2026-11-30 | p8 commit 1 | quiz.generate, quiz.verify (no keys sent), grading.rubric (learner answer delimited, no score from the model) + quiz-generate, quiz-verify, grading schemas; AssessmentTemplatesTest |
| P8-04 | `GENERATE_QUIZ` job: context, generate, schema, semantic validation, blind verificati… | L | ✅ | 2026-11-30 | p8 commit 2 | QuizGenerationJob: anchors + retrieval evidence (3 500 tokens), mutations offered as facts, quiz.generate (schema + repair), QuizValidator (§4.2: negation, 4 distinct options, all/none, key range, excerpt within evidence, debugging on a known mutation, rubric 2–4 with critical, model answer ≤ 120 words, Jaccard duplicates vs last 2 quizzes, revealing hints removed, key-length bias), blind quiz.verify without keys, one targeted regeneration, < 3 valid → INVALID_OUTPUT; explanation citations validated into references; AssessmentIT, QuizValidatorTest |
| P8-05 | Quiz APIs: generate, list, get (no answers) | S | ✅ | 2026-11-30 | p8 commit 2 | POST/GET /topics/{id}/quizzes, GET /quizzes/{id} (409 QUIZ_NOT_READY; no keys, rubric, model answer or explanation; verbatim masked excerpt; debugging shows the modified line) |
| P8-06 | Attempts: start/resume, answer upsert, hint reveal, submit with deterministic grading | M | ✅ | 2026-11-30 | p8 commit 2 | POST /quizzes/{id}/attempts (201 new / 200 resume; one IN_PROGRESS via partial index + ON CONFLICT), PUT answers (upsert, format checked), hint (recorded, never changes grading), submit (200 all deterministic / 202 with gradingJob) |
| P8-07 | Short-answer deterministic positive match + pre-checks | S | ✅ | 2026-11-30 | p8 commit 2 | GradingRules: normalised short-answer positive match; pre-checks (empty, < 3 words, copies the question) score 0 without the model; GradingRulesTest |
| P8-08 | Rubric grading: template, schema, aggregation, confidence, second opinion | L | ✅ | 2026-11-30 | p8 commit 2 | RubricGrader + grading.rubric: every criterion judged once, quotes must be in the answer, evidence ⊆ given ids; §5.3 aggregation in code; borderline → second opinion (seed 4242), disagreement keeps the lower score with LOW confidence; seed override added to GenerationRequest |
| P8-09 | `GRADE_ATTEMPT` job + `POST /evaluate` + pending when AI down | M | ✅ | 2026-11-30 | p8 commit 2 | GradingJob (GRADE_ATTEMPT): answer_evaluation row per run; AI down → answers PENDING, attempt PARTIALLY_PENDING, job FAILED AI_UNAVAILABLE; POST /attempts/{id}/evaluate (PENDING | ALL_FREE_TEXT) |
| P8-10 | Disputes API | S | ✅ | 2026-11-30 | p8 commit 2 | POST/DELETE …/answers/{qid}/dispute (reason ≤ 500, after submission only) |
| P8-11 | Attempt history APIs (per quiz, per project) | S | ✅ | 2026-11-30 | p8 commit 2 | GET /quizzes/{id}/attempts, GET /projects/{id}/attempts (Page, topicId filter, aiEvaluated, pending) |
| P8-12 | Practice home UI (S7) | M | ✅ | 2026-11-30 | p8 commit 3 | PracticePage: topic quiz rows per module (types, question count, best score, attempts; Start / Retake / New questions with inline job progress and E13), recent attempts, E20/E21; Practice tab in project nav; Take quiz from the lesson and the Learning Map; practice.test.tsx |
| P8-13 | Quiz runner UI (S7a): all types, hints, review step, autosave, leave guard | L | ✅ | 2026-11-30 | p8 commit 3 | QuizRunner: start/resume, one question per screen with progress dots, choice/boolean/text inputs (counter), hint on request, verbatim excerpt with Open in code and the labelled modification for debugging, autosave (server + session storage), review step listing unanswered, leave guard; practice.test.tsx + e2e/practice.spec.ts (axe at 1280/1024/768) |
| P8-14 | Attempt results UI (S7b): feedback, criteria, confidence, dispute, pending, retry/new | M | ✅ | 2026-11-30 | p8 commit 3 | AttemptResults: objective score and AI-evaluated answers separately, per-question feedback (your answer, correct/accepted/model answer, rubric judgements, AI-evaluated · model · confidence, misconception, explanation with validated citations, source links), Hint used, disputes, pending (E24) with Evaluate now, Retry / New questions / Back to lesson |
| P8-15 | Topic auto-complete on pass ≥ 70% | S | ✅ | 2026-11-30 | p8 commit 2 | AttemptScoring: fully graded attempt with score ≥ 0.70 → Topics.advance(COMPLETED) (AUTO); AssessmentIT |
| P8-16 | DS-GRD labelled set (owner + 1 rater) + grading evaluation (agreement, consistency, injection, calibration) | M | 🔵 | 2026-11-30 | p8 commit 4 | `aieval/ds-grd.yaml` grd-0.1: 10 questions, 50 answers, 6 injections. `GradingLiveAiIT` live (MODEL_EVALUATION Run #7): consistency 1.00, injection 5/5, 47/50 graded (3 INVALID_OUTPUT stay pending). Agreement 1.00 (±0.5) and 0.89 exact vs the **author draft only**. **Open:** owner + 1 rater labels via `docs/qa/G8_GRADING_RATER_SHEET.md`, then rerun with `-Dgrd.labels` |
| P8-17 | DS-QZ evaluation + E2E quiz journey → gate G8, release `v0.2.0-beta` | M | ✅ | 2026-11-30 | p8 commit 4 | `QuizLiveAiIT` (Run #7): v1 failed (constrained decoding drops optional keys). `quiz-generate-v2` (per-type `anyOf`), `quiz.generate`/`quiz.verify` v2, and the TRUE_FALSE options fix. 7b: qwen2.5:7b 14/14 valid 0.96; gemma3:4b 12/14 valid 0.88; qwen3:4b 0/14. Journey 8 live at API level (graded, dispute) + e2e dispute step. Review sheet `docs/qa/G8_REVIEW_SHEET.md`. Gate and tag pending owner |

### Phase 9 — Learning analytics

| ID | Task | Size | Status | Date | Commit | Notes |
|---|---|---|---|---|---|---|
| P9-01 | Flyway `V080`: learning_session, learning_event, concept_mastery | S | ✅ | 2026-12-01 | 7baa932 | `V080__progress.sql`: learning_session (partial unique: one open session), learning_event (type check, payload ≤ 2 KB, polymorphic ref), concept_mastery. ProgressIT |
| P9-02 | Event recording (listeners on lesson/explanation/assessment/learning events) + sessio… | M | ✅ | 2026-12-01 | 7baa932 | `shared.LearningActivity` from learning (TopicProgressWriter, path), lesson, explanation (incl. cache hits, tutor questions) and assessment (attempt, first hint, dispute); `progress.ActivityRecorder` after commit, own tx, failures logged. Session upsert per §8.7 with race guard. ProgressIT (rules, 8 concurrent events → 1 session); assertions in AssessmentIT/LessonIT/ExplanationIT |
| P9-03 | Mastery calculator (weights, bands) + recompute on grading/dispute | M | ✅ | 2026-12-01 | p9 commit 2 | `assessment.GradedAnswers` (graded answers with concepts, confidence, grader, dispute, time). `MasteryCalculator` (pure: 0.5^(age/14) × confidence × not-disputed; bands per AE §6). `MasteryUpdater` recomputes after QUIZ_ATTEMPTED / ANSWER_DISPUTED (own tx). MasteryCalculatorTest; AssessmentIT: dispute drops the answer from mastery and withdrawing restores it (AC-QZ-06). Also fixed a session race (a concurrent first event closed a fresh session) |
| P9-04 | Recommendation engine (scoring, reason codes, templates) | M | ✅ | 2026-12-01 | p9 commit 3 | `RecommendationEngine` (pure): AE §7.1 formula, candidates = open topics + stale completed ones, top 3 with at most one per kind, reason codes with facts (WEAK_CONCEPT, NEXT_IN_PATH, PREREQS_DONE, STALE), template text. A NEXT_TOPIC candidate with no reason is not recommended. `Topics.activePath` (learning API: status, difficulty, concepts, prerequisites, completion, anchor fan-in, learner level). RecommendationEngineTest (formula components, bands, staleness rules, kinds) |
| P9-05 | Progress APIs: summary, mastery, history, sessions, recommendations, reset | M | ✅ | 2026-12-01 | p9 commit 4 | `ProgressController` (API §9): summary (countable = non-optional active-path topics, rolling 7-day study time), mastery (fresh from evidence, bands, disputedExcluded, labels, topicIds), history (cursor, type filter, titles from metadata), sessions (cursor), recommendations (engine), reset (typed name, one transaction across learning/assessment/progress). New APIs: `Topics.conceptLabels/titles/resetProgress`, `assessment.AttemptHistory`. AssessmentIT (P9-05 + AC-PR-04), HistoryTitlesTest. OpenAPI + schema.d.ts regenerated. AC-PR-03 (restart) to be shown in P9-11 |
| P9-06 | Dashboard API + Dashboard UI (S1) | M | ✅ | 2026-12-01 | p9 commit 5 | `GET /dashboard` (DashboardService): continue learning (last unfinished lesson → next open topic → NO_PATH suggestion), ≤ 3 recommendations round-robin across projects, countable topic progress per project, last 8 activities; projects ordered by learning activity. `Projects.recent`. UI: Continue learning, Recommended next (reasons), AI status, Learning progress (labelled bars), Recent projects, Recent activity, installation + privacy in one card. Dashboard.test (data, E20), e2e/dashboard.spec (axe ×3), AssessmentIT |
| P9-07 | Progress UI (S8): topic progress, knowledge-estimate bands, history, assessments, recommendations, reset | L | ✅ | 2026-12-01 | p9 commit 6 | `/projects/[id]/progress` + Progress tab and breadcrumb. Topic progress (labelled bar, modules, quizzes, study time), knowledge estimate grouped by band with evidence counts and an ⓘ disclaimer, details popover (estimate labelled approximate, latest answer, disputed excluded, topic link), recommendations with Go, assessment history (objective + AI-evaluated), learning history by day with type filter and Load more, reset via menu → typed confirmation. No percentages for knowledge, no streaks/points/badges. progress.test (4: data, E20, E21/E22, reset), e2e/progress.spec (axe ×3, popover after its animation) |
| P9-08 | Weak-areas quiz (S) | S | ✅ | 2026-12-01 | p9 commit 7 | `POST /projects/{id}/quizzes/weak-areas` (409 NOT_ENOUGH_MASTERY_DATA). `assessment.WeakConcepts` SPI implemented by progress (bands NEEDS_REVIEW/DEVELOPING, weakest first); up to 3 active-path topics covering them; quiz kind WEAK_AREAS, no topic (never completes one). Job merges the topics' contexts (anchors interleaved), same validation, verification and repeat check. Practice page: Weak areas section + "Practice weak areas (N concepts)". AssessmentIT (generation, concepts tagged, 409 after reset), WeakAreasContextTest, practice.test |
| P9-09 | Optional coach note (S, off by default) | S | ✅ | 2026-12-01 | p9 commit 8 | `coach.note` v1 + `coach-note` schema on QUICK_TASK; `CoachNotes` (facts-only prompt, validation: no mastery claims, no topics outside the recommendations, ≤ 240 chars; cache per facts; failure = no note). First project recommendation only, never on the dashboard. `AiGateway.coachNotesEnabled`; toggle in Settings → AI → Resources; Progress page labels the note "Coach note · AI-generated". CoachNotesTest, AssessmentTemplatesTest, AssessmentIT (on/off, cache, dashboard), AiSettings.test, progress.test |
| P9-10 | Conditional (FR-157): global `/practice`, `/progress` indexes | S | ⏭ | 2026-12-01 | — | Skipped: FR-157 declined at G9 (D2). Project-scoped Practice and Progress tabs exist |
| P9-11 | AC coverage report (all MVP ACs → passing tests) → gate G9, release `v0.3.0-rc` | S | ✅ | 2026-12-01 | p9 commit 9 | `docs/qa/AC_COVERAGE.md`: 58 ACs, 55 covered, 3 partial (AC-QZ-07 rater labels, AC-AI-07 blocked-network run, AC-X-03 manual keyboard pass), 0 without tests. New tests for gaps: SearchIT stale-but-searchable (AC-AI-05), AssessmentIT second app instance on the same DB (AC-PR-03, AC-AI-03). Gate G9 and the tag await the owner |

### Phase 10 — Hardening & release

| ID | Task | Size | Status | Date | Commit | Notes |
|---|---|---|---|---|---|---|
| P10-01 | Security review (SEC checklist, egress test, injection fixtures, dependency audit, gitleaks) + fixes | M | 🔵 | 2026-12-01 | p10 commit 1 | SECURITY_TEST_REPORT §6: egress guard over the whole IT suite (AC-AI-07), secrets reach the model only masked, injection containment evidence, Ollama response bounds (QA-005 fixed), critical `cross-spawn` advisory fixed (override + shadcn → dev), REPO-1 resolved. **Open:** backend dependency scan (REL-06) and CI gitleaks result (REL-07), both blocked on CI access; CI red (issue #10) |
| P10-02 | Performance vs NFR-001…004, 070…073 + fixes → `PERFORMANCE.md` | M | ⬜ | | | |
| P10-03 | Resource tuning: memory modes measured, final default routing, JVM/PG settings | S | ⬜ | | | |
| P10-04 | Accessibility audit (axe all pages, keyboard flows, VoiceOver pass) + fixes | M | 🔵 | 2026-12-01 | p10 commit 2 | `docs/qa/ACCESSIBILITY_AUDIT.md`: axe on every page at 3 viewports (Practice home added), keyboard-only quiz journey, route-focus race fixed (the CI flake). **Open:** VoiceOver pass and full keyboard walkthrough (owner, manual) |
| P10-05 | Responsive audit 1280/1024/768 + fixes | S | ✅ | 2026-12-01 | p10 commit 2 | Every axe scan also asserts no horizontal page scrolling at ≥ 768 px (UX §8); all pages pass at 1280/1024/768. No fixes needed |
| P10-06 | Error-state audit: S10 catalogue E1–E26 each verified | M | ✅ | 2026-12-01 | p10 commit 3 | `docs/qa/ERROR_STATE_AUDIT.md`: all 26 states verified by automated tests. Found and fixed: E7 cold-model notice was missing (new `loading` SSE event from the backend; all streaming screens show it), and E17 had no panel test (added). ExplanationIT cold/warm test |
| P10-07 | Full E2E suite (13 journeys) in CI with stub Ollama | M | ⬜ | | | |
| P10-08 | Live smoke checklist with real Ollama (journeys 1, 4, 7, 8) | S | ⬜ | | | |
| P10-09 | Full AI evaluation re-run + README summary | M | ⬜ | | | |
| P10-10 | Full-stack Docker profile (app images, standalone Next, host.docker.internal) | M | ⬜ | | | |
| P10-11 | Retention & maintenance jobs verified (pruning, LRU caches, ANALYZE) | S | ⬜ | | | |
| P10-12 | Migration upgrade test from `v0.3.0-rc` schema with seed data | S | ✅ | 2026-12-01 | p10 commit 4 | `MigrationUpgradeIT`: a separate database migrated to the v0.1.0-alpha schema (V064), seeded (project, active path, topic, completed progress, the old quiz route and a user-chosen route), then upgraded to the latest. Data intact, V067 converts only the untouched default, new tables empty, nothing pending, rerun is a no-op. No migrations after V080 yet, so the v0.3.0-rc → current step is empty |
| P10-13 | User guide (`docs/USER_GUIDE.md`) + README final (setup, models, limitations) | M | ⬜ | | | |
| P10-14 | "About analysis" limitations page + Privacy page final review | S | ⬜ | | | |
| P10-15 | UX polish from pilot feedback (bounded list approved by the owner) | M | ⬜ | | | |
| P10-16 | Release `v1.0.0`: changelog, tag, final report → gate G10 | S | ⬜ | | | |

## 4. Issue log

Known defects and follow-ups discovered during implementation (severity: high / medium / low).

| # | Date | Phase/Task | Severity | Description | Status |
|---|---|---|---|---|---|
| 1 | 2026-11-29 | Repo | high | GitHub `origin/main` was force-pushed by a third party (commit 8844970: hidden auto-run `.vscode/tasks.json` executing an obfuscated "font" file, `.env` rule removed from `.gitignore`). Never checked out or executed locally. Local work is committed but **not pushed** until the owner secures the account and approves restoring `main` | Resolved 2026-12-01: 8844970 not in origin/main history, no .vscode/, `.env` ignored (P10-01 REL-08) |
| 2 | 2026-11-29 | P1-17 | low | On first page load React StrictMode's double effect moved focus to the page heading, so the first Tab skipped the skip link. Fixed in P2 (compare previous pathname) | Fixed |
| 3 | 2026-11-29 | P2-09 | low | "Embedding yields to interactive generation" (MODEL_ROUTING §8) has no producer yet; implemented with the indexing pipeline (P4) | Deferred to P4 |
| 5 | 2026-11-29 | QA | medium | QA-001: connection test reports a non-Ollama server as `MODEL_NOT_INSTALLED` (docs/qa/QA_REPORT.md) | Open |
| 6 | 2026-11-29 | QA | medium | QA-002: per-task routing PUT clears omitted options (removes `num_predict` cap) | Open |
| 7 | 2026-11-29 | QA | low | QA-003: health check reports OK when qwen3:4b produced no answer token | Open |
| 8 | 2026-11-29 | QA | low | QA-004: Tomcat-level 400s are HTML, not Problem Details | Accepted (P10-01): early rejection is safer; no information leak |
| 9 | 2026-11-29 | QA | low | QA-005: Ollama response sizes not bounded | Fixed 2026-12-01 (P10-01): 32 MB JSON, 1 MB lines, 8 M chars of answer |
| 10 | 2026-12-01 | CI | high | GitHub Actions red since 2026-11-30 (last green 0583d77): critical `cross-spawn` audit (fixed in P10-01), an intermittent e2e focus test at 1024 px, intermittent backend verify failures on the runner only | Open (needs CI logs) |
| 4 | 2026-11-29 | P2-16 | low | Privacy page items "clear caches" and "per-project data size" need projects/caches (P3/P4); not shown as placeholders | Deferred to P3/P4 |

## 5. Gate log

| Gate | Date | Evidence | Owner decision | Notes |
|---|---|---|---|---|
| G0 | 2026-11-29 | Roadmap set + specs | Approved (owner instructed Phase 1 start) | |
| G1 | 2026-11-29 | Phase 1 report, screenshots, test results | Treated as approved: owner asked to "implement the next approved milestone" | Please confirm or raise review findings |
| G2a | | docs/MODEL_EVALUATION.md run #1 | Pending | Routing proposals 1–4 |
| G2 | | Phase 2 report | Pending | Owner asked for Phase 3 (secure import) without recording a G2 decision |
| G3 | 2026-11-29 | Phase 3 report, SECURITY_TEST_REPORT §4 | Approved ("approved, proceed to Phase 4") | G2/G2a routing proposals were not part of this approval; defaults unchanged |
