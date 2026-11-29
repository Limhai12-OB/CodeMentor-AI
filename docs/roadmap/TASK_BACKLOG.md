# CodeMentor AI — Task Backlog

Version 1.0 · 2026-11-29 · Companion to [IMPLEMENTATION_ROADMAP.md](IMPLEMENTATION_ROADMAP.md) · Status lives in [STATUS_TRACKER.md](STATUS_TRACKER.md)

**How to use:** pick the lowest-numbered task whose dependencies are Done (see the tracker). Follow the task protocol (ROADMAP §6.1) and the [Definition of Done](DEFINITION_OF_DONE.md). Tasks are sized for one coding-agent session: **S** ≤ 2 h, **M** 2–4 h, **L** 4–8 h. A task that grows beyond L is split here first (new IDs appended with a letter, e.g. `P4-18a`).

**Reference abbreviations:** PRD = `product/PRD.md` · SA/BA/RP/SEC/FE/TS = `architecture/` SYSTEM_ARCHITECTURE / BACKEND_ARCHITECTURE / REPOSITORY_PROCESSING / SECURITY_ARCHITECTURE / FRONTEND_ARCHITECTURE / TESTING_STRATEGY · MR/RAG/PD/LG/AE/EV = `ai/` MODEL_ROUTING / RAG_SPECIFICATION / PROMPT_DESIGN / LESSON_GENERATION / ASSESSMENT_ENGINE / AI_EVALUATION · DB/ER/IX = `database/` DATABASE_DESIGN / ENTITY_RELATIONSHIPS / INDEXING_STRATEGY · AI_ARCH = `architecture/AI_ARCHITECTURE.md` · AI_PIPELINE = `ai/AI_PIPELINE.md` · ROADMAP = `roadmap/IMPLEMENTATION_ROADMAP.md` · API = `api/API_CONTRACTS.md` · DSY/UX/SC/IS = `design/` DESIGN_SYSTEM / UX_SPECIFICATION / SCREEN_SPECIFICATION / INTERACTION_SPECIFICATION.

---

## Phase 0 — Project preparation

| ID | Task | Refs | Deps | Size | Done when |
|---|---|---|---|---|---|
| P0-01 | Repository bootstrap (README, `.gitignore`, remote `main`) | — | — | S | Pushed ✅ |
| P0-02 | Product docs: PRD, personas, stories, MVP scope | `product/` | P0-01 | L | Pushed ✅ |
| P0-03 | Technical specs: architecture, design, AI engine, database, API | `architecture/`, `design/`, `ai/`, `database/`, `api/` | P0-02 | L | Pushed ✅ |
| P0-04 | `docs/DEVELOPMENT_STANDARDS.md`: Java/TS conventions, package layout per module, naming, logging & error rules, test naming (`AC_…`), Conventional Commits, review checklist, `.editorconfig` | BA §2–3, ROADMAP §6 | P0-03 | M | Doc + `.editorconfig` pushed. Referenced from CLAUDE.md |
| P0-05 | `docs/SETUP.md`: prerequisite versions (Java 21, Node 24, pnpm, Docker, Ollama ≥ 0.40), `ollama pull` list, ports, data dir, `.env` creation from `.env.example`, troubleshooting | SA §5 | P0-03 | S | A fresh machine can follow it (checked against the owner's machine) |
| P0-06 | Roadmap, phase breakdown, backlog, DoD, status tracker | `roadmap/` | P0-03 | M | Pushed ✅ |

## Phase 1 — Application foundation

| ID | Task | Refs | Deps | Size | Done when |
|---|---|---|---|---|---|
| P1-01 | Backend skeleton: Maven wrapper, latest stable Spring Boot (pinned), Java 21, `com.codementor`, app boots | SA §4, ADR-7 | P0-05 | S | `./mvnw verify` green. App starts on 127.0.0.1:8080 |
| P1-02 | Build quality: Spotless, JaCoCo (gates configured but enforced from P3), Surefire/Failsafe split (`*Test`/`*IT`) | BA §9, TS §12 | P1-01 | S | `verify` runs format check + both suites |
| P1-03 | Spring Modulith + platform modules (`shared`, `security`, `observability`, `jobs`, `workspace`) with `package-info` allowed deps. `ApplicationModules.verify()` test | BA §2 | P1-01 | M | Verification test passes. Illegal dependency test fixture fails as expected |
| P1-04 | Typed configuration `codementor.*` (`@ConfigurationProperties` + validation). Profiles `dev`, `test` | SA §5.3 | P1-01 | S | Invalid config fails fast with a clear message (test) |
| P1-05 | Error handling: Problem Details advice, `ErrorCode` catalogue enum, correlation-ID filter, `error_event` recorder | API §2.4, §11.3, SA §7.5 | P1-03, P1-11 | M | Tests: validation error shape, unknown error → `INTERNAL_ERROR` without stack trace, correlation ID echoed |
| P1-06 | Logging: Logback console/JSON/file, MDC (correlationId, jobId), `MaskingConverter` hook (patterns plugged in P3-03) | SA §7.1 | P1-05 | S | Log format test. MDC present in request logs |
| P1-07 | Security baseline: loopback bind, Host allow-list filter, CORS, `X-CodeMentor-Client` check on non-GET, security headers | SEC §8 | P1-03 | M | Tests: `Host: evil.com` → 403, missing header → 403, foreign Origin → 403 |
| P1-08 | Health & info: Actuator (`health`, `info`, `metrics`), DB health, `GET /system/info` | SA §7, API §11.2 | P1-11 | S | Endpoint tests. Actuator limited to listed endpoints |
| P1-09 | springdoc OpenAPI + build-time snapshot export (`backend/openapi.json`) + diff script | API header, TS §9.1 | P1-01 | S | Snapshot generated. CI script detects drift |
| P1-10 | `docker-compose.yml`: pinned `pgvector/pgvector:pg17` digest on 127.0.0.1, init script (app role, `vector` extension), `.env.example` | DB §1, SEC §12 | P0-05 | S | `docker compose up -d db` healthy. App role isn't superuser |
| P1-11 | Flyway `V001` platform, `V002` Modulith event publication, `V003` jobs. Startup assertion pgvector ≥ 0.8.0 | DB §3, §11–12 | P1-10 | M | Migrations apply on empty DB. Assertion test |
| P1-12 | Testcontainers base class (`AbstractIntegrationTest`, same image digest) + migration test | TS §6 | P1-11 | S | `*IT` suite runs locally and in CI |
| P1-13 | Jobs core: registry, executors, state machine, cancel tokens, SSE `/jobs/{id}/events`, `GET/POST /jobs*`, startup recovery (`RUNNING` → `INTERRUPTED`) | BA §6, API §11.1 | P1-11 | L | Tests: state transitions, SSE sequence, recovery on restart, cancel |
| P1-14 | Frontend skeleton: Next.js (pinned), TS strict, ESLint, Vitest + Testing Library + MSW, pnpm scripts, `-H 127.0.0.1` | FE §1 | P0-05 | S | `pnpm lint typecheck test build` green |
| P1-15 | Design tokens: `globals.css` (dark default + light), Tailwind mapping, self-hosted Inter/JetBrains Mono, automated contrast test | DSY §2 | P1-14 | M | Contrast test passes for all pairs in DSY §2.1 + syntax colours |
| P1-16 | shadcn/ui primitives installed and themed. Button/Input/Badge variants and states | DSY §3.1 | P1-15 | M | Component tests for variants/states |
| P1-17 | App shell: sidebar (expanded / rail / drawer), top bar, breadcrumbs, theme toggle (no flash), skip link, focus to `h1` on navigation. **Only implemented sections appear in the sidebar** (no placeholders) | UX §3, IS §2 | P1-16 | L | Component + Playwright tests at 1280/1024/768. Keyboard navigation works |
| P1-18 | Common components: `EmptyState`, `ErrorState`, skeletons, `StatusBadge`, `ConfirmDialog` (typed confirm), `CopyCommand`, `JobProgress` (props-driven), `AiLabel` | DSY §3.2 | P1-16 | M | Component tests incl. a11y (jest-axe) |
| P1-19 | API client: `openapi-typescript` generation, typed fetch (headers, correlation ID, Problem Details → `ApiError`), TanStack Query setup, SSE stream utility | FE §7–8 | P1-09, P1-14 | M | Unit tests for error mapping, SSE parser (split chunks, heartbeats) |
| P1-20 | Backend connectivity: top-bar status + global "backend unreachable" banner with retry (E23) using `/system/info` | SC E23, IS §16 | P1-19, P1-08 | S | MSW tests for up/down/recovery |
| P1-21 | Dev-only component gallery `/__gallery` (excluded from prod build) + Playwright screenshots both themes + axe | DSY §6 | P1-18 | S | Screenshots in CI artifacts. Axe clean |
| P1-22 | GitHub Actions: backend verify, frontend checks, OpenAPI diff + TS type check, gitleaks, dependency audit | TS §12 | P1-09, P1-14 | M | CI green on `main` |

## Phase 2 — Ollama integration

| ID | Task | Refs | Deps | Size | Done when |
|---|---|---|---|---|---|
| P2-01 | Flyway `V010`: `ai_runtime_config` (+seed), `model_route` (+default routes), `model_profile`, `ai_generation_log` | DB §9 | P1-11 | S | Migration + repository tests. Seeds match MR §4 |
| P2-02 | `OllamaClient` read APIs: `/api/version`, `/api/tags`, `/api/show`, `/api/ps`. Timeouts. Defensive non-2xx parsing | MR §7.1–7.2, §7.7 | P1-03 | M | WireMock tests incl. unknown error bodies |
| P2-03 | `OllamaClient` chat: NDJSON streaming (content/thinking channels, stats), non-streaming, `format` schema | MR §7.4–7.5 | P2-02 | M | Tests: split lines, thinking chunks, missing `done`, timeouts |
| P2-04 | `OllamaClient` embed + load/unload (`/api/generate` with `keep_alive`) | MR §6, §7.6 | P2-02 | S | Tests: batch embed, dimension, unload request shape |
| P2-05 | Connection management: status probe, circuit breaker, `GET /ai/status` | MR §7.1, API §10 | P2-02 | S | Tests: up → down → backoff → recovery |
| P2-06 | Model discovery: `model_profile` upsert, capabilities/thinking/context parsing, embedding dimension probe. `GET /ai/models`, `POST /ai/models/refresh` | MR §1, §7.2, DB §9.3 | P2-04, P2-01 | M | Tests with recorded `/api/show` payloads of the five local models |
| P2-07 | `ModelRouter`: resolution, availability check, fallback (never for EMBEDDING), options (think per capability, num_ctx clamp, thinking allowance) | MR §4–5 | P2-06 | M | Unit tests per MR §5 flow branches |
| P2-08 | `GenerationGate` (priority queue + permits) + `GenerationRegistry` + `POST /generations/{id}/cancel` | BA §6, MR §8, API §6.3 | P2-03 | M | Concurrency tests: priority order, release on cancel/error |
| P2-09 | Load policy + memory guard (`/api/ps`, CodeMentor-loaded tracking, unload before switching) | MR §6 | P2-07, P2-04 | M | Tests per mode (BALANCED / LOW_MEMORY / PERFORMANCE) |
| P2-10 | `PromptTemplateRegistry` (JMustache, front-matter, versions) + `StructuredOutputRunner` (validate, one repair) | PD §5, AI_PIPELINE §6 | P2-03 | M | Tests: missing variable fails. Repair path. Second failure → `INVALID_OUTPUT` |
| P2-11 | Settings APIs: `/ai/connection` (+test), `/ai/routing` (bulk + per task), `/ai/runtime`, `/ai/settings` (+reset), `If-Match` versions, validations | API §10, SEC §11 | P2-07 | M | Tests: non-loopback confirmation, uninstalled model 422, embedding change → `REINDEX_REQUIRED` |
| P2-12 | Health check service: sequential probes, unload after, `POST /ai/health-check` | MR §7.3 | P2-09 | S | WireMock tests. Probe order sequential |
| P2-13 | **Live verification (`-Plive-ai`)**: error body format, mid-stream error, disconnect stops generation, qwen3 `think` behaviour. Update MR [Verify M2] items | MR §7.7–7.8, AI_PIPELINE §9 | P2-03, P2-08 | M | Results recorded. MR updated. Cancellation contingency chosen |
| P2-14 | **Model evaluation run #1** (DS-PERF): load/TTFT/tokens/s, thinking overhead, resident memory, JSON validity per model → `docs/MODEL_EVALUATION.md`. Routing recommendation (gate **G2a**) | EV §7, §9 | P2-13 | M | Report pushed. Owner reviewed G2a |
| P2-15 | AI Settings UI (S9): connection, installed models, routing table, resources, loaded models, health panel, all states | SC S9, IS §11 | P2-11, P2-12, P1-18 | L | Component tests (states). Manual check against real Ollama |
| P2-16 | Global AI status pill + popover, degraded-mode hook (`useAiAvailability`), Privacy page (S9a) | SC S0, S9a, FR-136/140/141 | P2-05, P1-17 | M | Tests: ready/degraded/unavailable rendering. Privacy facts from `/system/info` |

## Phase 3 — Project import

| ID | Task | Refs | Deps | Size | Done when |
|---|---|---|---|---|---|
| P3-01 | Flyway `V020`: `project`, `project_language`, `project_file`, `processing_diagnostic` | DB §4.1–4.4 | P1-11 | S | Migration + constraint tests (paths, github source check) |
| P3-02 | `workspace`: data dir layout (0700), `PathGuard` | SEC §4 | P1-03 | M | Fuzz + table tests (traversal, symlink, uninventoried). ≥ 90% coverage |
| P3-03 | `security`: `SecretScanner`, `SecretMasker`, filename rules. Plug patterns into log masking | SEC §6 | P1-06 | M | Corpus tests (true positives, placeholders not flagged). Log masking test |
| P3-04 | `SafeZipExtractor` + adversarial fixtures (slip, absolute, drive, symlink, hardlink, bomb ratio/total, entries, size, nested, duplicate, case collision, truncated) | SEC §3, RP §2.3 | P3-02 | L | All fixtures rejected with codes. No residue (filesystem snapshot) |
| P3-05 | ZIP intake: streamed multipart, signature check, SHA-256, limits. `POST /imports/zip`, `GET /imports/duplicates` | RP §2.1, API §3.2 | P3-01, P1-13 | M | Tests: 413/415, hash, duplicate lookup |
| P3-06 | `GithubUrlValidator` + SSRF corpus | SEC §5.1 | P1-03 | S | Corpus test: zero network calls for invalid URLs |
| P3-07 | GitHub client: resolve ref→SHA, zipball streaming with redirect allow-list, limits, error mapping. `POST /imports/github/resolve`, `POST /imports/github` | RP §2.2, SEC §5.2, API §3.2 | P3-06, P3-05 | M | WireMock tests: 404, 403 rate limit (`Retry-After`), redirect to foreign host refused |
| P3-08 | Inventory & filtering: walk (`NOFOLLOW_LINKS`), DIR rows, default ignores, `.gitignore` (S), binary/encoding, language + role detection | RP §2.4, §3 | P3-04 | M | Table tests per rule. `broken-syntax` fixture |
| P3-09 | Scan stage: sensitive flags, masked ranges, counters, diagnostics | RP §2.5 | P3-03, P3-08 | S | `secrets-project` fixture: flags + masks correct |
| P3-10 | Import pipeline: `IMPORT_PIPELINE` stages EXTRACTING → SCANNING (temporary terminal `READY` until P4 adds ANALYZING), cancel/failure cleanup, `ProjectSourceReady` event | RP §1, §9 | P3-05, P3-09, P1-13 | M | IT: success, cancel at each stage, failure cleanup (AC-IMP-10) |
| P3-11 | Projects API: list/get/patch/opened/delete (`confirmName`), workspace deletion listener after commit | API §3, DB §4.1 | P3-01 | M | Tests: AC-IMP-11, cascade, typed confirmation |
| P3-12 | Files API: lazy tree, content (masked, sensitive → null, ETag), metadata (pre-analysis subset) | API §5 | P3-02, P3-09 | M | Tests: AC-IMP-09 (no secret values returned), 304 |
| P3-13 | Import UI (S2): ZIP/GitHub tabs, dropzone, client SHA-256 + duplicate warning, upload progress (XHR), validation errors, privacy card | SC S2, IS §12 | P3-05, P3-07, P1-18 | L | Component tests for all S2 states |
| P3-14 | Processing view + jobs indicator: `JobProgress` with SSE + polling fallback, stage stepper, cancel | SC S2, IS §7, §9 | P3-10, P1-19 | M | Tests: SSE → polling fallback, cancel flow |
| P3-15 | My Projects (S1a): list, status badges, rename, delete dialog (typed confirmation) | SC S1a | P3-11 | M | Component tests. Empty state E1 |
| P3-16 | `FileTree` component (ARIA tree, lazy, flags) + minimal project Files page (plain text viewer, sensitive notice). Monaco comes in P6 | SC S5, UX §9 | P3-12 | M | Keyboard tree tests. Sensitive notice |
| P3-17 | E2E smoke: import fixture ZIP → files visible. Malicious ZIP → clear error | TS §9.3 | P3-13…P3-16 | S | Playwright green in CI |
| P3-18 | Security test report (ZIP, PathGuard, SSRF, secrets) + docs/status update → gate **G3** | SEC §15, TS §10 | P3-17 | S | Report in phase notes. Coverage ≥ 90% on security packages |

## Phase 4 — Repository intelligence (Java first, then JS/TS)

### 4a Java analysis
| ID | Task | Refs | Deps | Size | Done when |
|---|---|---|---|---|---|
| P4-01 | Flyway `V030`: analysis tables (technology*, external_dependency, symbol, symbol_relation*, file_dependency, route, entry_point, module_*, file_analysis_cache) | DB §4.5–4.12 | P3-01 | M | Migration + constraint tests (`ck_relation_target`) |
| P4-02 | `codeintel`: `LanguageAnalyzer` SPI, `FileAnalysis` model, registry, per-file timeout/size guard | RP §4.1 | P1-03 | S | Unit tests. Timeout yields diagnostic, not exception |
| P4-03 | Java analyzer (JavaParser): types, members, imports, annotations, modifiers, Javadoc, line ranges | RP §4.2 | P4-02 | L | Construct-level tests (records, nested, generics, enums) |
| P4-04 | Java framework extractors: stereotypes, routes, injection, beans, JPA, Spring Data, Lombok synthetics | RP §4.2 | P4-03 | L | Tests per construct |
| P4-05 | Java references: calls (scope text, arity), instantiations, type uses | RP §4.2 | P4-03 | M | Tests |
| P4-06 | ANALYZING stage: parallel parse, `file_analysis_cache`, batch persist, parse_status, diagnostics, `ProjectAnalyzed` event | RP §4.1, §9, DB §4.12 | P4-01, P4-03 | L | IT: re-run idempotent. Cache hit on duplicate import |
| P4-07 | Java import + inheritance resolution | RP §5.1–5.2 | P4-06 | M | Tests: single/on-demand/same-package, external |
| P4-08 | Java call resolution with confidence (EXACT / NAME_MATCH / AMBIGUOUS / UNRESOLVED) | RP §5.3 | P4-07, P4-05 | L | Tests incl. overload ambiguity, interface receiver, `var` receiver |
| P4-09 | Technology detection (Maven/Gradle/package.json/config) + external dependencies + evidence | RP §5.4, FR-023 | P4-06 | M | AC-INT-02 test |
| P4-10 | Entry points + routes persistence. File roles finalised | RP §5.4, FR-031 | P4-04, P4-06 | S | Tests on fixture |
| P4-11 | Module graph, metrics (fan-in/out, centrality), layers, complexity indicators | RP §5.4 | P4-08 | M | Tests on fixture graph |
| P4-12 | Fixture `spring-petshop` + golden files + determinism test | TS §3, §5 | P4-11, P4-09, P4-10 | M | AC-INT-01, AC-INT-08 pass |
| P4-13 | Code-intelligence APIs: outline, symbols, symbol detail, relations, definition | API §6.1 | P4-08 | M | API tests incl. confidence filters |

### 4b Indexing & search
| ID | Task | Refs | Deps | Size | Done when |
|---|---|---|---|---|---|
| P4-14 | Flyway `V040`: index_version, file_index_state, chunk (generated tsvectors), chunk_embedding, embedding_cache, vector_index_registry + 1024 HNSW partial index, `project.active_index_version_id` FK | DB §5, IX §4.2 | P4-01 | M | Migration test. `EXPLAIN` shows index use for the HNSW query |
| P4-15 | Chunker: symbol-based units, statement-boundary splitting, class headers, doc/config/module-code chunks, windows. Masking applied | RAG §3, RP §7 | P4-06 | L | Golden chunk tests. No chunk from sensitive files |
| P4-16 | FTS fields (identifier splitter) + keyword search repository | IX §3, RAG §3.3 | P4-14, P4-15 | M | Tests: `getPetById` ↔ "pet by id". AC-INT-05 |
| P4-17 | Index version lifecycle + INDEXING stage (chunks before embeddings), atomic swap, STALE on model change | RP §8, DB §5.1 | P4-15, P2-11 | M | IT: swap atomic, old version usable until swap |
| P4-18 | Embedding pipeline: batches, cache (digest-aware), adaptive batch size, resume, cancel, yield to interactive | RP §8, MR §7.6, §8 | P4-17, P2-04, P2-08 | L | IT with WireMock deterministic embeddings. Resume after restart |
| P4-19 | Vector search: exact (≤ 20k) vs HNSW iterative scan, dimension-aware query builder | IX §4.3 | P4-18 | M | Tests: both paths, plan check, project isolation (AC-INT-07) |
| P4-20 | Hybrid retrieval (RRF SQL, symbol hits, filters) + `POST /search` + `POST /analysis`, `GET /analysis/status` | IX §5, API §4, §6.2 | P4-16, P4-19 | M | API tests. `KEYWORD_ONLY` fallback |
| P4-21 | Retrieval evaluation suite (stub in CI + live) for `spring-petshop`. Tune weights → `MODEL_EVALUATION.md` | EV §4, TS §8 | P4-20 | M | Hybrid recall@10 ≥ 0.80 (live) recorded |
| P4-22 | Search UI (S5a): query, modes, filters, results, preview (simple code viewer until Monaco), banners | SC S5a, IS §3.2 | P4-20, P1-18 | M | Component tests (E4, E11, E12) |
| P4-23 | Related symbols endpoint (structural first, then similar code) | API §6.1 | P4-13, P4-19 | S | Tests: reasons + ordering |

### 4c Project overview
| ID | Task | Refs | Deps | Size | Done when |
|---|---|---|---|---|---|
| P4-24 | Overview APIs: overview, technologies, structure, modules (+files), entry points, routes, dependencies, complexity, diagnostics | API §4 | P4-12 | M | API tests (AC-OV-01 data) |
| P4-25 | Overview UI (S3): facts panels, React Flow module graph + layers toggle, analysis status card (narrative card arrives in P6) | SC S3 | P4-24 | L | Component tests. AC-OV-02 interaction |
| P4-26 | Performance benchmark NFR-001 on generated Java fixtures → `docs/PERFORMANCE.md` | TS §11 | P4-12 | S | Timings recorded vs targets |
| P4-27 | Project status integration: header stepper, PARTIAL state, resume indexing action | SC E2/E3/E16 | P4-17, P3-14 | S | Tests for each status |

### 4d JavaScript & TypeScript
| ID | Task | Refs | Deps | Size | Done when |
|---|---|---|---|---|---|
| P4-28 | **Tree-sitter spike** (macOS arm64 native + linux/arm64 + linux/amd64 containers, throughput, memory soak) → decision gate **G4a** | RP §6.3 | P4-02 | M | Spike report. Go/fallback decided by owner |
| P4-29 | JS/TS analyzer core (queries): modules, ESM/CJS imports/exports, classes, functions, types, React components | RP §4.3 | P4-28 (go) | L | Construct tests (JS, TS, TSX) |
| P4-30 | JS/TS framework extractors: Express, Next.js App/Pages routes, NestJS, hooks/JSX | RP §4.3 | P4-29 | M | Tests per framework |
| P4-31 | JS/TS import resolution (relative, index, tsconfig paths/extends, workspaces) + call rules | RP §5.1, §5.3 | P4-29 | L | AC-INT-03 + resolution tests |
| P4-32 | Fixtures `express-todo`, `next-blog`, `nest-shop`, `mixed-monorepo` + goldens | TS §3 | P4-30, P4-31 | M | Golden tests pass |
| P4-33 | **Conditional (only if G4a = fallback):** TS compiler-API extractor worker behind `LanguageAnalyzer` | RP §6.4 | P4-28 | L | Same construct tests pass via the fallback |
| P4-34 | Retrieval evaluation for JS/TS fixtures + chunker coverage for TS/TSX | EV §4 | P4-32, P4-21 | S | Metrics recorded |

## Phase 5 — Learning path

| ID | Task | Refs | Deps | Size | Done when |
|---|---|---|---|---|---|
| P5-01 | Flyway `V060` (path part): learner_profile/familiarity, concept_candidate(+anchor), learning_path, learning_module, topic, topic_concept, topic_prerequisite (+trigger), topic_anchor. `V061`: topic_progress | DB §7.1–7.6, §8.9 | P4-01 | M | Migration + partial unique (one ACTIVE path) tests |
| P5-02 | `grounding` module: `ContextAssembler` (facts, evidence blocks, escaping, budgets), `AnchorValidator` | RAG §8, PD §2.1 | P4-20, P2-10 | L | Tests: escaping, budget packing, sensitive fail-closed |
| P5-03 | Concept catalogue (YAML) + `ConceptRule` engine + candidates/anchors (Java rules. JS/TS rules after P4d) | LG §2 | P4-12, P5-01 | M | Fixture candidates match expected list |
| P5-04 | Learner profile API + onboarding form UI | API §7, SC S4 | P5-01, P1-18 | M | Tests: upsert. Form a11y |
| P5-05 | Templates `path.outline`, `module.topics` + schemas | LG §3, PD §5 | P2-10 | S | Template render + schema tests |
| P5-06 | `GENERATE_PATH` job: outline + per-module calls, semantic validation, DAG repair, clamps, personalisation, atomic activate/archive | LG §3, FR-053–057, FR-061 | P5-02, P5-03, P5-05 | L | Stub-model tests (AC-LP-01…04, AC-LP-07). No partial path on failure |
| P5-07 | Learning path APIs: paths, active, modules, topics, topic detail | API §7.2 | P5-06 | M | API tests |
| P5-08 | Topic progress minimal: `PUT /topics/{id}/progress`, status in topic responses | API §7.2, DB §8.9 | P5-01 | S | Upsert tests (no duplicate rows) |
| P5-09 | Learning Map UI (S4): lanes, nodes, prerequisite highlighting, details panel, recommended next (simple rule), map/list toggle | SC S4, IS §5.1 | P5-07, P5-08 | L | Component + keyboard tests. List view a11y |
| P5-10 | **Conditional (FR-157 approved):** global `/learning-paths` index | UX §2.1 | P5-07 | S | Only built if approved |
| P5-11 | Path history (archived, read-only) UI | SC S4 | P5-09 | S | E25 state test |
| P5-12 | Path generation progress + failure/retry UI | SC E10 | P5-06, P3-14 | S | Tests |
| P5-13 | Prompt/validation hardening from stub adversarial cases (invalid anchors, cycles, schema failures) | AI_PIPELINE §6 | P5-06 | S | Adversarial suite green |
| P5-14 | Live evaluation: paths for fixtures, validation stats, latency → gate **G5** | EV §3 | P5-09 | M | Report. Owner review |

## Phase 6 — Code Deep Dive

| ID | Task | Refs | Deps | Size | Done when |
|---|---|---|---|---|---|
| P6-01 | Flyway `V050`: explanation, chat_message | DB §6 | P4-14 | S | Migration tests |
| P6-02 | `CitationParser`/`CitationValidator` + streaming citation filter | AI_ARCH §11, PD §6 | P5-02 | M | Adversarial tests (split tokens, unknown IDs, ranges, sensitive). AC-DD-03 |
| P6-03 | Context recipes for SYMBOL/RANGE/FILE/CONCEPT targets | RAG §8.2, LG §5.1 | P5-02, P4-23 | M | Tests: priority packing, related facts |
| P6-04 | Templates `explanation.*`, `chat.answer`, `chat.rewrite_query`, `overview.narrative` + snapshot tests | PD §5 | P2-10 | M | Render/budget/snapshot tests |
| P6-05 | Explanation service + SSE endpoint, cache, limited evidence, section validation | API §6.3, LG §5 | P6-02, P6-03, P6-04, P6-01 | L | IT with stub model: event order, cache hit, AC-DD-02/04 |
| P6-06 | Cancellation wiring (endpoint + disconnect), using the P2-13 result | MR §7.8 | P6-05 | S | AC-DD-06 test (≤ 2 s) |
| P6-07 | Tutor chat service (query rewrite, history window) + endpoints | API §6.4, RAG §4 | P6-05 | M | IT tests |
| P6-08 | Overview narrative endpoint + Overview card | FR-048, SC S3 | P6-05, P4-25 | S | AC-OV-03/04 |
| P6-09 | Concept quick-explain endpoint | API §6.4 | P6-05 | S | Tests |
| P6-10 | Monaco `CodeViewer`: themes, read-only, decorations (masked/cited/selection/diagnostics), lazy load | DSY §2.1, SC S5 | P3-16, P1-15 | M | Component tests (mocked Monaco) + E2E |
| P6-11 | Workspace layout: resizable panes, tabs, breadcrumb, URL state, responsive segments | SC S5, UX §8, IS §4 | P6-10 | L | Playwright at 1280/1024/768 |
| P6-12 | Explorer integration: FileTree + outline + go-to-definition | IS §4 | P6-11, P4-13 | M | Tests |
| P6-13 | Target selection: selection toolbar, code lenses, context menu | IS §4 | P6-11 | M | Tests (range limit message) |
| P6-14 | Deep Dive Explain tab: streaming view, sections, citation chips, sources, related code, depth control, all states | SC S5, IS §8 | P6-05, P6-13 | L | Component tests (E5–E8, E17–E19) |
| P6-15 | Chat tab + Tutor page (S5b) + Info tab (deterministic facts) | SC S5, S5b | P6-07, P6-14 | M | Tests |
| P6-16 | Learning links: concept chips → topic, "Find in learning path", return-path pill | SC S5, IS §2.2 | P6-14, P5-07 | S | Tests |
| P6-17 | Grounding evaluation (DS-EXP, DS-CIT) + manual quality review | EV §3, §5 | P6-15 | M | 100% displayed citation validity. Ratings recorded |
| P6-18 | E2E journeys (explore → explain → citation → stop. Sensitive file) + docs → gate **G6**, release `v0.1.0-alpha` | TS §9.3 | P6-17 | M | E2E green. Release notes |

## Phase 7 — Lessons

| ID | Task | Refs | Deps | Size | Done when |
|---|---|---|---|---|---|
| P7-01 | Flyway `V060b`: lesson, lesson_reference | DB §7.7–7.8 | P5-01 | S | Partial unique (one READY) test |
| P7-02 | `ExcerptRenderer` + lesson section parser + validation rules | LG §4.3, AI_ARCH §11.3 | P6-02 | M | Tests: verbatim excerpts, missing sections, grounding check |
| P7-03 | Templates `lesson.generate`, `lesson-addon` schema | LG §4.2 | P2-10 | S | Render/schema tests |
| P7-04 | Lesson service: streamed generation, versioning (keep old), add-ons, references, viewed/complete | LG §4, API §7.2 | P7-01…P7-03 | L | IT: AC-LP-05/06 |
| P7-05 | Prefetch next lesson (background, idle-only, cancellable) | LG §4.4 | P7-04 | S | Tests: yields to interactive |
| P7-06 | Lesson APIs: get, project list, recent | API §7.2 | P7-04 | S | API tests |
| P7-07 | Lesson UI (S6): reading layout, sections, excerpts, knowledge checks, right rail, footer nav, regenerate, states | SC S6 | P7-06 | L | Component tests (E9, E17) |
| P7-08 | Topic progress integration: auto IN_PROGRESS/COMPLETED, undo toasts, map updates | IS §5.2 | P7-04, P5-09 | S | Tests |
| P7-09 | Project lessons list. **Conditional** global `/lessons` index (FR-157) | SC S6a | P7-06 | S | Tests |
| P7-10 | Adversarial stub tests (invalid excerpts, failure keeps old version) | TS §7.2 | P7-04 | S | Green |
| P7-11 | Live evaluation DS-LES → gate **G7** | EV §3 | P7-07 | M | Report |

## Phase 8 — Practice Lab

| ID | Task | Refs | Deps | Size | Done when |
|---|---|---|---|---|---|
| P8-01 | Flyway `V070`: quiz, quiz_question(+concept, reference), quiz_attempt, quiz_answer, answer_evaluation | DB §8.1–8.6 | P5-01 | M | Migration + check constraint tests |
| P8-02 | Mutation operators (Java first. JS/TS/React/Express after P4d) | AE §4.4 | P4-03 | M | Tests per operator (AST-accurate) |
| P8-03 | Templates `quiz.generate`, `quiz.verify` + schemas | AE §4.1, §4.3 | P2-10 | S | Render/schema tests |
| P8-04 | `GENERATE_QUIZ` job: context, generate, schema, semantic validation, blind verification, targeted regeneration | AE §4 | P8-01…P8-03, P5-02 | L | Stub tests (AC-QZ-01/02) |
| P8-05 | Quiz APIs: generate, list, get (no answers) | API §8 | P8-04 | S | Test: answers never exposed |
| P8-06 | Attempts: start/resume, answer upsert, hint reveal, submit with deterministic grading | API §8, AE §2 | P8-05 | M | AC-QZ-03. Upsert no duplicates |
| P8-07 | Short-answer deterministic positive match + pre-checks | AE §5.1 | P8-06 | S | Tests |
| P8-08 | Rubric grading: template, schema, aggregation, confidence, second opinion | AE §5.2–5.4 | P8-03, P8-06 | L | Tests: score rules, confidence bands, injection answer |
| P8-09 | `GRADE_ATTEMPT` job + `POST /evaluate` + pending when AI down | AE §5.6, API §8 | P8-08 | M | AC-QZ-04/05 |
| P8-10 | Disputes API | API §8 | P8-06 | S | AC-QZ-06 (mastery exclusion verified in P9) |
| P8-11 | Attempt history APIs (per quiz, per project) | API §8 | P8-06 | S | Tests |
| P8-12 | Practice home UI (S7) | SC S7 | P8-05, P8-11 | M | Component tests (E21) |
| P8-13 | Quiz runner UI (S7a): all types, hints, review step, autosave, leave guard | SC S7a, IS §6 | P8-06 | L | Component + keyboard tests |
| P8-14 | Attempt results UI (S7b): feedback, criteria, confidence, dispute, pending, retry/new | SC S7b | P8-09, P8-10 | M | Component tests (E24) |
| P8-15 | Topic auto-complete on pass ≥ 70% | FR-058 | P8-09, P5-08 | S | AC-PR-01 (partial) |
| P8-16 | DS-GRD labelled set (owner + 1 rater) + grading evaluation (agreement, consistency, injection) | EV §2–3 | P8-09 | M | G5 targets reported |
| P8-17 | DS-QZ evaluation + E2E quiz journey → gate **G8**, release `v0.2.0-beta` | EV §3, TS §9.3 | P8-14, P8-16 | M | Report. E2E green |

## Phase 9 — Learning analytics

| ID | Task | Refs | Deps | Size | Done when |
|---|---|---|---|---|---|
| P9-01 | Flyway `V080`: learning_session, learning_event, concept_mastery | DB §8.7–8.10 | P5-01 | S | Partial unique (one open session) test |
| P9-02 | Event recording (listeners on lesson/explanation/assessment/learning events) + session upsert | DB §8.7–8.8, BA §5.2 | P9-01 | M | Tests: session rules, no duplicate sessions |
| P9-03 | Mastery calculator (weights, bands) + recompute on grading/dispute | AE §6 | P9-01, P8-09 | M | AC-PR-02 (mastery part), AC-QZ-06 |
| P9-04 | Recommendation engine (scoring, reason codes, templates) | AE §7.1 | P9-03 | M | Formula tests |
| P9-05 | Progress APIs: summary, mastery, history, sessions, recommendations, reset | API §9 | P9-02…P9-04 | M | AC-PR-03/04 |
| P9-06 | Dashboard API + Dashboard UI (S1) | SC S1, API §9 | P9-05 | M | Component tests (E1, E5, E20) |
| P9-07 | Progress UI (S8): topic progress, knowledge-estimate bands, history, assessments, recommendations, reset | SC S8 | P9-05 | L | Component tests (E20–E22). No raw percentages for mastery |
| P9-08 | Weak-areas quiz (S) | AE §4, FR-099 | P9-03, P8-04 | S | Tests |
| P9-09 | Optional coach note (S, off by default) | AE §7.2 | P9-04 | S | Validation tests |
| P9-10 | **Conditional (FR-157):** global `/practice`, `/progress` indexes | UX §2.1 | P9-07 | S | Only if approved |
| P9-11 | AC coverage report (all MVP ACs → passing tests) → gate **G9**, release `v0.3.0-rc` | TS §13 | P9-07, P4-34 | S | Report. Gaps listed |

## Phase 10 — Hardening & release

| ID | Task | Refs | Deps | Size | Done when |
|---|---|---|---|---|---|
| P10-01 | Security review (SEC checklist, egress test, injection fixtures, dependency audit, gitleaks) + fixes | SEC, TS §10 | P9-11 | M | Report. No high findings open |
| P10-02 | Performance vs NFR-001…004, 070…073 + fixes → `PERFORMANCE.md` | PRD §8 | P9-11 | M | Targets met or documented |
| P10-03 | Resource tuning: memory modes measured, final default routing, JVM/PG settings | MR §2, §6 | P10-02 | S | `MODEL_EVALUATION.md` decision recorded |
| P10-04 | Accessibility audit (axe all pages, keyboard flows, VoiceOver pass) + fixes | UX §9 | P9-11 | M | AC-X-03 |
| P10-05 | Responsive audit 1280/1024/768 + fixes | UX §8 | P9-11 | S | Screenshots reviewed |
| P10-06 | Error-state audit: S10 catalogue E1–E26 each verified | SC S10 | P9-11 | M | Checklist complete |
| P10-07 | Full E2E suite (13 journeys) in CI with stub Ollama | TS §9.3 | P10-06 | M | Green |
| P10-08 | Live smoke checklist with real Ollama (journeys 1, 4, 7, 8) | TS §9.3 | P10-07 | S | Checklist signed |
| P10-09 | Full AI evaluation re-run + README summary | EV §10 | P10-03 | M | Report |
| P10-10 | Full-stack Docker profile (app images, standalone Next, host.docker.internal) | SA §5.2 | P9-11 | M | `docker compose --profile app up` works |
| P10-11 | Retention & maintenance jobs verified (pruning, LRU caches, ANALYZE) | DB §10, IX §8 | P9-11 | S | Tests |
| P10-12 | Migration upgrade test from `v0.3.0-rc` schema with seed data | TS §6 | P9-11 | S | Green |
| P10-13 | User guide (`docs/USER_GUIDE.md`) + README final (setup, models, limitations) | — | P10-08 | M | Reviewed by owner |
| P10-14 | "About analysis" limitations page + Privacy page final review | SC S9b, RP §5.3 | P10-06 | S | Content matches implementation |
| P10-15 | UX polish from pilot feedback (bounded list approved by the owner) | — | P10-06 | M | Approved items done |
| P10-16 | Release `v1.0.0`: changelog, tag, final report → gate **G10** | ROADMAP §4 | all | S | Tag pushed |

## Backlog totals
| Phase | P0 | P1 | P2 | P3 | P4 | P5 | P6 | P7 | P8 | P9 | P10 | Total |
|---|---|---|---|---|---|---|---|---|---|---|---|---|
| Tasks | 6 | 22 | 16 | 18 | 34 | 14 | 18 | 11 | 17 | 11 | 16 | **183** |

Conditional tasks (built only if their condition holds): P4-33 (Tree-sitter fallback), P5-10 / P7-09 global index / P9-10 (FR-157 approval).
