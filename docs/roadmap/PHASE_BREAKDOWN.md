# CodeMentor AI — Phase Breakdown

Version 1.0 · 2026-11-29 · Companion to [IMPLEMENTATION_ROADMAP.md](IMPLEMENTATION_ROADMAP.md). Task IDs refer to [TASK_BACKLOG.md](TASK_BACKLOG.md). Completion rules: [DEFINITION_OF_DONE.md](DEFINITION_OF_DONE.md).

Each phase lists: **Objective · Scope (in/out) · Tasks & subtasks · Dependencies · Risks · Deliverables · Testing · Definition of done · Gate.**

---

## Phase 0 — Project preparation
**Objective:** a shared, written basis for building: what, how, in which order, and to what standard.

**Scope:** in: product/technical specs, development standards, git & CI strategy, environment setup guide, roadmap. Out: any application code.

**Tasks:**
- P0-01…P0-03, P0-06 (done): repository, PRD set, architecture/design/AI/database/API specs, roadmap set.
- **P0-04 Development standards**. Subtasks: Java conventions (records for DTOs, package-private internals, constructor injection, no field injection), TS conventions (feature folders, hooks, no `any`, no default exports for components), logging & error rules (no content in logs), test naming (`AC_IMP_02_…`), Conventional Commits, review checklist, `.editorconfig`.
- **P0-05 Setup guide**. Subtasks: prerequisite versions, `ollama pull` commands for the five models, `.env` from `.env.example`, ports, data dir, troubleshooting (Ollama not running, port conflicts, Docker memory).

**Dependencies:** none. **Risks:** specs too large to follow → mitigated by task-level spec references.
**Deliverables:** `docs/` specification set, `DEVELOPMENT_STANDARDS.md`, `SETUP.md`, `roadmap/`.
**Testing:** document cross-reference checks (requirement IDs resolve, links valid).
**DoD:** all P0 tasks done, the owner has reviewed the roadmap. **Gate G0.**

---

## Phase 1 — Application foundation
**Objective:** a running, tested skeleton of all three tiers with the design system, ready for features.

**Scope:** in: backend skeleton (modules, config, errors, logging, security baseline, health, OpenAPI, jobs core), Compose + Postgres/pgvector + Flyway platform migrations, frontend skeleton (tokens, primitives, shell, common states, API client, gallery), CI. Out: any product feature, sidebar entries for unbuilt sections.

**Tasks & subtasks:**
| Group | Tasks | Key subtasks |
|---|---|---|
| Backend core | P1-01…P1-09 | Pinned versions. Modulith verify. Typed config. Problem Details + error catalogue. Correlation IDs. Logback + masking hook. Host/CORS/CSRF header filters. Actuator + `/system/info`. OpenAPI snapshot |
| Data | P1-10…P1-12 | Compose with digest-pinned image bound to 127.0.0.1. App role non-superuser. `V001–V003`. pgvector ≥ 0.8 assertion. Testcontainers base |
| Jobs | P1-13 | Registry, executors, state machine, SSE, recovery |
| Frontend | P1-14…P1-21 | Next.js strict TS. Tokens + contrast test. shadcn themed. Shell (expanded/rail/drawer). Common states. Typed API client + SSE util. Connectivity banner. Dev gallery |
| CI | P1-22 | Backend, frontend, OpenAPI diff, gitleaks, audits |

**Dependencies:** P0. **Risks:** version churn (Spring Boot / Next.js majors) → pin at P1-01/P1-14. Theme flash / a11y regressions → gallery + axe in CI.
**Deliverables:** `backend/`, `frontend/`, `docker-compose.yml`, `.env.example`, CI workflow, gallery screenshots.
**Testing:** Modulith verify. Security filter tests. Migration IT. Jobs IT. Frontend component + a11y tests. Playwright shell tests at 1280/1024/768. Contrast test.
**DoD:** `./mvnw verify` and `pnpm lint typecheck test build` green locally and in CI. The app shell loads and shows real backend connectivity. Both themes pass contrast. **Gate G1** (owner reviews look & feel).

---

## Phase 2 — Ollama integration
**Objective:** reliable, observable, resource-conscious access to local models, configurable in the UI, with every undocumented Ollama behaviour verified before features rely on it.

**Scope:** in: Ollama client (read, chat stream/structured, embed, load/unload), status & circuit breaker, discovery + dimension probe, router, generation gate, load policy + memory guard, prompt registry + structured runner, settings APIs, health check, live verification, evaluation run #1, AI Settings UI, AI status pill, Privacy page. Out: any AI feature (explanations etc.), model download.

**Tasks & subtasks:**
| Group | Tasks | Key subtasks |
|---|---|---|
| Persistence | P2-01 | Config tables + seeds |
| Client | P2-02…P2-04 | Timeouts. Defensive error parsing. NDJSON with thinking channel. Embed batching. Unload |
| Runtime services | P2-05…P2-10 | Status + backoff. Discovery (capabilities, thinking values, context length, verified dimension). Router (fallbacks, think per capability). Gate (priority). Load policy (BALANCED/LOW/PERF). Templates + structured runner |
| APIs | P2-11, P2-12 | Connection/routing/runtime with `If-Match`. Health check (sequential + unload) |
| Verification | P2-13, P2-14 | Live tests for [Verify M2] items. DS-PERF evaluation. Routing recommendation |
| UI | P2-15, P2-16 | S9 all states. Status pill. S9a |

**Dependencies:** P1. **Risks:** qwen3:4b always-on thinking latency → measured at **G2a**, routing may switch. Ollama keeps generating after disconnect → contingency (MR §7.8). Memory pressure → memory guard + measurements.
**Deliverables:** `ai` module, AI settings UI, `docs/MODEL_EVALUATION.md` run #1, updated MODEL_ROUTING [Verify M2] items.
**Testing:** WireMock unit/IT for every client path and error. Router/gate/load-policy unit tests. Live suite (`-Plive-ai`) on the owner's machine. UI state tests.
**DoD:** AC-AI-01…07 pass (AC-AI-07 egress partially. The full egress test is in P10). Settings persist across restarts. Health reflects Ollama up/down. **Checkpoint G2a** (evaluation review) and **Gate G2**. Release `v0.0.1-foundation`.

---

## Phase 3 — Project import
**Objective:** bring projects in safely and visibly: ZIP and public GitHub, validated, extracted, filtered, scanned, with status and metadata.

**Scope:** in: inventory tables, PathGuard, secret scanning/masking, safe extraction, ZIP + GitHub intake, inventory & filtering, scan stage, pipeline (to SCANNING), projects/files APIs, Import UI, processing view, My Projects, FileTree + minimal viewer. Out: parsing/analysis (P4), Monaco & explanations (P6), private repos.

**Tasks & subtasks:**
| Group | Tasks | Key subtasks |
|---|---|---|
| Foundations | P3-01…P3-04 | `V020`. PathGuard double check (filesystem + inventory). Secret rules + log masking. Extractor with all SEC §3 rules |
| Intake | P3-05…P3-07 | Streaming upload + hash + duplicates. URL validator (SSRF corpus). GitHub resolve/download with redirect allow-list |
| Processing | P3-08…P3-10 | Ignore/binary/encoding/roles/languages. Sensitive flags + masked ranges. Job stages, cancel, cleanup |
| APIs | P3-11, P3-12 | CRUD + typed delete. Tree/content/metadata |
| UI | P3-13…P3-16 | S2 states. Processing view + jobs indicator. S1a. FileTree (ARIA) |
| Verification | P3-17, P3-18 | E2E smoke. Security report |

**Dependencies:** P1 (jobs, security baseline). Independent of P2. **Risks:** ZIP edge cases → exhaustive fixtures. GitHub rate limits → clear errors + ZIP fallback. Secret false negatives → layered rules, best-effort statement.
**Deliverables:** `ingestion`, `project`, `workspace`, `security` modules. Import UI. Security test report.
**Testing:** adversarial ZIP suite. PathGuard fuzzing. SSRF corpus. Secrets corpus (AC-IMP-09: no secret in any response/log). Pipeline IT (cancel/failure cleanup). Component tests. E2E smoke.
**DoD:** AC-IMP-01…12 pass (AC-IMP-01 with "READY" meaning scanned, until P4 adds analysis). Security packages ≥ 90% coverage. **Gate G3.**

---

## Phase 4 — Repository intelligence
**Objective:** deterministic understanding of the codebase and searchable evidence: **Java first**, then JavaScript/TypeScript. Ends with the Project Overview.

**Scope:** in: analysis tables, analyzer SPI, Java analyzer + frameworks + references, analysis stage with cache, resolution with confidence, technologies, entry points, routes, module graph, golden fixtures, code-intelligence APIs, indexing tables, chunker, FTS, index versions, embeddings, vector + hybrid search, retrieval evaluation, Search UI, related symbols, Overview APIs/UI, performance benchmark, Tree-sitter spike, JS/TS analyzers + resolution + fixtures. Out: AI narrative (P6), flow tracing UI (Phase 2 product), languages beyond Java/JS/TS.

**Sub-phases & subtasks:**
| Sub-phase | Tasks | Exit criterion |
|---|---|---|
| **4a Java analysis** | P4-01…P4-13 | `spring-petshop` goldens pass. Deterministic. APIs return symbols/relations with confidence |
| **4b Indexing & search** | P4-14…P4-23 | Keyword search immediately after analysis. Embeddings resumable. Hybrid recall@10 ≥ 0.80 (live) on Java fixture. Search UI |
| **4c Overview** | P4-24…P4-27 | Overview shows real facts (AC-OV-01/02). NFR-001 measured |
| **4d JS/TS** | P4-28…P4-34 | **G4a** decision. JS/TS goldens pass. Retrieval measured on JS/TS fixtures |

**Dependencies:** P3 (inventory), P2 (embeddings, for 4b). 4d can overlap P5/P6 but must finish before P9-11/P10. **Risks:** Tree-sitter JNI (spike + fallback). Resolution complexity creep (stick to the documented rules, label confidence). Embedding throughput (measured, background, keyword-first). HNSW filter recall (exact path for small projects).
**Deliverables:** `codeintel`, `analysis`, `indexing`, `search` modules. Overview + Search UI. `PERFORMANCE.md`. Retrieval section of `MODEL_EVALUATION.md`. Spike report.
**Testing:** construct tests. Golden files. Determinism. Resolution confidence tests. Chunker goldens. FTS/vector/hybrid repository tests with plan checks. Retrieval suite (stub CI + live). API + UI tests. Benchmark.
**DoD:** AC-INT-01…08, AC-OV-01/02 pass for Java (4a–4c) and JS/TS (4d). **Gate G4** after 4c (Java). 4d closes with its own report before G9.

---

## Phase 5 — Learning path
**Objective:** turn project knowledge into a personalised, validated learning roadmap the learner can navigate.

**Scope:** in: learning tables + topic_progress, grounding module (assembler, anchor validator), concept catalogue + candidates, learner profile + onboarding, path templates, generation job with validation/repair/personalisation/activation, path APIs, minimal topic progress, Learning Map UI, path history, generation progress UI, adversarial hardening, live evaluation. Conditional: global Learning Paths index (FR-157). Out: lessons (P7), quizzes (P8), mastery-based recommendations (P9. P5 uses a simple next-topic rule).

**Tasks & subtasks:** P5-01…P5-14. Key subtasks: concept rules for Java constructs first (JS/TS rules added when P4d lands). Two-stage generation (outline + per module). Deterministic post-processing (anchor-ID validation, DAG repair, clamps, optional flags). Map with prerequisite highlighting and a list alternative.
**Dependencies:** P4a–4c, P2. **Risks:** small-model path quality → validation + regeneration, evaluation at G5. Over-long generation → per-module calls with progress.
**Deliverables:** `learning` + `grounding` modules, onboarding + Learning Map UI, evaluation report.
**Testing:** stub-model pipeline tests (invalid anchors, cycles, schema failures). API tests. UI component/keyboard tests. Live evaluation of fixture paths.
**DoD:** AC-LP-01…04, AC-LP-07 pass. ≥ 90% of topics have valid anchors (PRD G4) on fixtures. **Gate G5.**

---

## Phase 6 — Code Deep Dive
**Objective:** the core learning workspace. Select any code and get a grounded, streamed explanation with verifiable evidence.

**Scope:** in: explanation/chat tables, citation validation + streaming filter, context recipes, templates, explanation service + cache + cancel, tutor chat, overview narrative, concept quick-explain, Monaco viewer, workspace layout, explorer + outline + go-to-definition, selection/code lenses, Explain/Chat/Info tabs, learning links, grounding evaluation, E2E. Out: flow tracing narration (Phase 2 product), editing code.

**Tasks & subtasks:** P6-01…P6-18. Key subtasks: in-stream citation canonicalisation (never display invalid citations). Related code from deterministic relations. Limited-evidence banner. Thinking progress indicator (qwen3). Cancellation per the P2-13 findings. Responsive workspace (three panes → segments).
**Dependencies:** P4 (search, related symbols), P5 (grounding, topic links), P2 (gate, router). **Risks:** latency with always-thinking models (routing decision from G2a). Monaco bundle size (lazy loading). Citation quality (validator + evaluation).
**Deliverables:** `explanation` module, Code Deep Dive + Tutor UI, overview narrative, grounding evaluation, release `v0.1.0-alpha`.
**Testing:** adversarial citation tests. SSE IT (event order, cache, cancel ≤ 2 s). Template snapshots. Component tests for all panel states. Playwright journeys. DS-EXP/DS-CIT live evaluation + manual review.
**DoD:** AC-DD-01…06, AC-OV-03/04 pass. 100% displayed citation validity. **Gate G6** → **Explore alpha**.

---

## Phase 7 — Lessons
**Objective:** progressive, grounded lessons per topic, persisted and versioned, with a focused reading experience and topic progress.

**Scope:** in: lesson tables, excerpt renderer + section parser/validation, lesson templates, lesson service (stream, versions, add-ons, references), prefetch, lesson APIs, Lesson UI, topic progress integration, project lessons list (global index conditional), adversarial tests, evaluation. Out: quizzes (P8).

**Tasks & subtasks:** P7-01…P7-11. Key subtasks: verbatim excerpts only. Required vs optional sections. Old version kept until success. Prefetch yields to interactive work.
**Dependencies:** P5, P6 (citation machinery). **Risks:** lesson length/latency → streaming + prefetch. Section compliance by small models → lenient parser + add-on fill.
**Deliverables:** `lesson` module, Lesson UI, DS-LES report.
**Testing:** parser/excerpt unit tests. IT for versioning and failure. Component tests. Live evaluation.
**DoD:** AC-LP-05/06 pass. Lesson checklist ≥ 4.0/5 on DS-LES (EV §3) or a documented decision. **Gate G7.**

---

## Phase 8 — Practice Lab
**Objective:** reliable practice with evidence-grounded questions, honest grading, and teaching feedback.

**Scope:** in: assessment tables, mutation operators, quiz/verification templates, generation job with blind verification, quiz/attempt APIs (upsert answers, hints, submit), short-answer matching, rubric grading with confidence and second opinion, grading job + pending, disputes, history, Practice home/runner/results UI, topic auto-complete, DS-GRD/DS-QZ evaluation, E2E. Out: coding exercises (Phase 2 product), weak-area quiz (P9, needs mastery).

**Tasks & subtasks:** P8-01…P8-17.
**Dependencies:** P5 (topics, grounding), P7 (topic flow), P4 (AST for mutations). **Risks:** ambiguous questions → blind verification. Grading reliability → per-criterion rubric, deterministic aggregation, confidence, disputes, measured agreement. Labelled dataset effort → scheduled with the owner (P8-16).
**Deliverables:** `assessment` module, Practice UI, grading evaluation report, release `v0.2.0-beta`.
**Testing:** operator tests. Stub pipeline tests (validation, verification drops, regeneration). "Answers never exposed" test. Grading rule tests (aggregation, confidence, injection). IT for pending/AI-down. UI tests. Live DS-QZ/DS-GRD.
**DoD:** AC-QZ-01…07 pass. PRD G5 targets met or documented. **Gate G8** → **Learn beta** + pilot go/no-go.

---

## Phase 9 — Learning analytics
**Objective:** show learners where they stand and what to do next, honestly.

**Scope:** in: session/event/mastery tables, event recording + sessions, mastery calculator, recommendation engine, progress APIs, Dashboard and Progress UI, weak-areas quiz (S), coach note (S, off by default), conditional global indexes, AC coverage report. Out: gamification, exports, advanced analytics charts.

**Tasks & subtasks:** P9-01…P9-11.
**Dependencies:** P7, P8. **Risks:** over-claiming mastery → bands + evidence counts + disclaimers (UX §6). Event noise → defined event types only.
**Deliverables:** `progress` module, Dashboard + Progress UI, AC coverage report, release `v0.3.0-rc`.
**Testing:** session upsert tests (no duplicates). Mastery/recommendation formula tests. API tests incl. reset. UI tests (no raw mastery percentages).
**DoD:** AC-PR-01…04 pass. All MVP ACs mapped to passing tests (P9-11). **Gate G9.**

---

## Phase 10 — Hardening & release
**Objective:** a dependable, documented, measured v1.0.0 MVP.

**Scope:** in: security review, performance and resource tuning, accessibility/responsive/error-state audits, full E2E, live smoke, full AI evaluation, Docker full-stack profile, retention verification, upgrade test, user guide, limitation pages, bounded UX polish, release. Out: new features.

**Tasks & subtasks:** P10-01…P10-16.
**Dependencies:** P9 (+ P4d). **Risks:** late findings → audits start with checklists that have been maintained since P1. Pilot feedback scope creep → owner-approved bounded list (P10-15).
**Deliverables:** reports (security, performance, a11y, evaluation), `USER_GUIDE.md`, final README, `v1.0.0` tag.
**Testing:** everything in TESTING_STRATEGY at full scope.
**DoD:** release DoD (DEFINITION_OF_DONE §5). **Gate G10.**
