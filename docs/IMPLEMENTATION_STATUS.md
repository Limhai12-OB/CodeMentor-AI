# Implementation Status

Last updated: 2026-12-01

Task-level progress, gates, and pending decisions are tracked in **[roadmap/STATUS_TRACKER.md](roadmap/STATUS_TRACKER.md)**. This file summarises what works for users and developers.

| Phase | Status |
|---|---|
| P0 Project preparation | ✅ All 6 tasks done (incl. development standards and setup guide) |
| P1 Application foundation | ✅ Done |
| P2 Ollama integration | ✅ Implemented and verified (no recorded G2 decision; the owner proceeded to P3) |
| P3 Project import | ✅ Done (G3 approved) |
| P4 Repository intelligence | ✅ Done (G4a, G4 approved) |
| P5 Learning path | ✅ Done (G5 approved) |
| P6 Code Deep Dive | ✅ Done (G6 approved, v0.1.0-alpha) |
| P7 Lessons | ✅ Done (G7 approved) |
| P8 Practice Lab | ✅ Done (G8 approved, v0.2.0-beta). Question review and two-rater grading labels before v1.0 |
| P9 Learning analytics | ✅ Done (G9 approved, v0.3.0-rc). FR-157 global indexes declined |
| P10 Hardening & release | ✅ Done (G10 approved, v1.0.0, [release notes](releases/v1.0.0.md)). NFR-073 restated to ≤ 12×. Open after release: human quality reviews, VoiceOver/keyboard pass, blocked-network run |

## After v1.0.0: UI refresh (owner request, 2026-12-01)

- Every project tab shares one header (identity, status, tabs with icons); consistent margins.
- Visual refresh of the design tokens (both themes; contrast re-verified), Learning Map topic cards, a readable architecture graph with hover tracing, themed dropdowns, example questions in the Tutor, a start panel in the Code editor, a rebalanced Dashboard.
- Fixed: on long pages the whole document scrolled (issue #11). Details in [CHANGELOG](../CHANGELOG.md) and [DESIGN_SYSTEM changelog](design/DESIGN_SYSTEM.md).

## Working today (Phase 3): secure project import

- **Import a project** from a ZIP (drag-and-drop, up to 200 MB) or a **public GitHub URL** (branch or tag optional). The UI warns when the identical archive or commit was imported before.
- **Safe by construction** (SECURITY_ARCHITECTURE §3–7, §16):
  - Every archive entry is checked before it's written: zip slip, absolute paths, links, bombs, size and count limits, duplicates, malformed archives.
  - Nothing from a repository is executed. No builds, installs, scripts or `git`.
  - GitHub is reached without credentials, and only at `api.github.com` and `codeload.github.com`.
  - Failed or cancelled imports leave nothing behind, and show the reason and a fix.
- **Inventory:**
  - Every file and folder is recorded with language, role, size, lines and encoding.
  - Dependencies and build output (`node_modules`, `target`, `dist`, …), lockfiles, minified files, binaries, files over 1 MB and root `.gitignore` matches are listed but marked ignored. The rules are configurable (`codementor.import.filter`).
  - **Secrets:** `.env`, keys and credential files are hidden entirely; token values in normal files are masked.
- **Screens:**
  - Import, with live progress and cancel.
  - **My Projects**: list, rename, delete with typed confirmation.
  - **Project files**: keyboard-accessible tree and a plain-text viewer.
  - Dashboard: recent projects and the Import action.
- Since Phase 4, every import also runs analysis and indexing (below).

## Working since Phase 4 (in progress): repository intelligence
- **Java analysis (4a):** symbols, imports, inheritance, calls with confidence (EXACT / NAME_MATCH / AMBIGUOUS with candidates / UNRESOLVED, never guessed), Spring roles, routes, injection, JPA and Spring Data relations, technologies with evidence lines, entry points, module graph with layers and centrality. Files that fail to parse get a diagnostic and the import continues. API: outline, symbol search/detail, relations, go-to-definition.
- **Search index (4b, backend):** syntax-aware chunks (sensitive files never; secrets masked first), weighted full-text search with identifier splitting, embeddings computed in a background job (cache, adaptive batches, pauses for interactive AI, resumable), atomic index swap, hybrid search (keyword + semantic + symbol, RRF), related symbols, re-analysis / index rebuild, analysis status. Without Ollama, search works keyword-only and says so.
- **Retrieval quality (measured, live bge-m3):** hybrid recall@10 0.983 on the 30-query petshop set (target 0.80); see MODEL_EVALUATION.md Run #2. A stub suite guards against regressions on every build.
- **Search screen:** Files and Search tabs on every project; hybrid/keyword/semantic modes, filters (language, path, role, symbol kind) kept in the URL, highlighted snippets, keyboard navigation, a preview with the matched lines, and "Open in Files" at the range. Banners say when semantic search is still building, unavailable, or needs "Resume indexing".
- **Overview screen (4c):** each project opens on its Overview: technologies with clickable evidence lines, languages, an interactive module graph (or a Layers list), entry points, routes and key components, folder structure, analysis/index status with Re-index and Re-analyze, and size/complexity indicators. A stage stepper shows running jobs; an import stopped during analysis keeps the project.
- **Measured performance:** a generated 1 000-file project imports and analyzes in 2.8 s (target 2 min); see `docs/PERFORMANCE.md` for caveats.
- **JavaScript / TypeScript (4d, Tree-sitter):**
  - Extracted: modules, ESM and CommonJS imports/exports, classes, functions, React components and hooks, TS types, JSX usage, and calls.
  - Routes: Express (with router mount prefixes), Next.js App and Pages, and NestJS decorator routes with injection.
  - Imports resolve through relative paths, tsconfig/jsconfig aliases and npm/pnpm workspaces.
  - Covered by four fixture projects with reviewed golden files.
  - Search quality, live bge-m3 hybrid recall@10: next-blog 0.933, express-todo 1.000.

## Working since Phase 9 (v0.3.0-rc): learning analytics
- **Learning history (recorded, not shown yet):**
  - opening and finishing lessons, topic status changes, new learning paths, explanations and tutor questions, quiz attempts, first hint use, and disputes are recorded per project;
  - only metadata is stored (type, what it refers to, small values such as a score), never your answers or messages.
- **Study sessions:** activity is grouped into study sessions. A session ends after 30 idle minutes, and only gaps of up to 5 minutes count as study time.
- **Knowledge estimates (computed, not shown yet):** per concept, from your graded quiz answers.
  - Recent answers count more (half the weight every 14 days), and less confident AI grades count less.
  - Disputed answers don't count.
  - The estimate is shown as a band (not enough data, needs review, developing, strong), never as "mastered".
  - It updates whenever a quiz is graded or a grade is disputed.
- **Recommendations (engine only, not shown yet):** up to 3 suggestions: the next topic in your path, a topic whose concept you're weak on, or a finished topic worth revisiting. Each comes with the facts behind it ("your last 3 answers on it were mostly incorrect"). The text comes from templates, not from the model.
- **Progress APIs:** summary (topics completed per module, quizzes taken, study time this week), knowledge estimates, history, sessions, recommendations, and a reset that needs the project name typed. The reset keeps paths, lessons and quizzes.
- **Dashboard:**
  - **Continue learning:** your unfinished lesson, or the next topic, or an offer to generate a path.
  - **Recommended next:** up to 3 recommendations across projects, with their reasons.
  - **Learning progress:** topics completed per project.
  - **Recent activity:** your latest learning actions across projects.
  - AI status and recent projects stay; installation facts and privacy now share one card.
- **Progress tab (per project):**
  - **Topic progress:** per module.
  - **Knowledge estimate:** shown as bands with how many answers they're based on. The number appears only in details, labelled approximate. Disputed answers are listed as excluded.
  - **Recommendations** with their reasons.
  - **Assessment history.**
  - **Learning history:** by day, with a filter and Load more.
  - **Reset progress:** you type the project name to confirm.
- **Practice weak areas:** when a concept needs review or is developing, the Practice tab offers one quiz across the topics that cover it. It uses the same quality checks as topic quizzes.
- **Coach note (optional, off by default):** a one-sentence study tip from the quick-task model, written only from your recommendations and labelled AI-generated. Notes that claim mastery or mention other topics are dropped. Turn it on in Settings → AI → Resources.
- **Acceptance criteria:** all 58 MVP criteria have passing automated tests (`docs/qa/AC_COVERAGE.md`). Three are partial and need a manual or human step: two-rater grading labels, a run with outbound network blocked, and a keyboard walkthrough.

## Working since Phase 8 (v0.2.0-beta): quizzes and grading
- **Quizzes per topic (API):** 3–10 questions of six types (multiple choice, true/false, code reading, explanation, short answer, debugging).
  - Code is the project's own lines, inserted by the system.
  - Debugging questions are about a deterministic change, such as a removed `@Transactional` or a flipped condition. The model never invents bugs.
- **Quality checks before you see a question:**
  - deterministic validation (four distinct options, no "all/none of the above", no "NOT" questions, excerpts inside the evidence, rubrics with a critical criterion, no repeats of recent quizzes, hints that would give the answer away are removed);
  - a second model answers each question without the key, and questions it disagrees with are dropped;
  - one targeted retry, then the quiz fails if fewer than 3 questions survive.
- **Grading:**
  - objective answers and exact short answers are graded by code;
  - written answers are judged criterion by criterion by the model, and the score is computed by code (0 / 0.5 / 1);
  - borderline grades get a second opinion and a confidence level;
  - while Ollama is down, written answers wait as *pending* and can be evaluated later.
- **Also:** answers stay hidden until submission, hints are recorded but never change the grade, grades can be disputed, attempt history is kept, and passing with ≥ 70% completes the topic.
- **Practice Lab (screens):**
  - a Practice tab per project with a quiz row per topic (Start, Retake, New questions, live generation progress);
  - the quiz runner (one question per screen, hints, autosave, a review step);
  - results with feedback, the rubric, confidence, sources, disputes and pending evaluations;
  - "Take quiz" links from the lesson and the Learning Map.
- **Evaluated live** (MODEL_EVALUATION Run #7):
  - **Quizzes (DS-QZ, 14 topics):** qwen2.5:7b 14/14 quizzes, 0.96 of generated questions valid. gemma3:4b 12/14, 0.88. qwen3:4b 0/14 (reasoning uses up the output budget). Since G8, gemma3:4b writes quizzes and qwen2.5:7b checks them.
  - **Grading (DS-GRD, 50 answers):** the same score on 3 seeds for 47/47, and no injection gained marks. Agreement with the labels is provisional until two raters have scored the set. 3 of 50 gradings failed format checks and stay pending.
- **Not yet:**
  - human review of the generated questions (`docs/qa/G8_REVIEW_SHEET.md`);
  - two-rater grading labels (`docs/qa/G8_GRADING_RATER_SHEET.md`).

## Working since Phase 7: lessons
- **A lesson for every topic, built from your code:**
  - concept, why it exists here, how this project implements it, step-by-step walkthrough, analogy, common mistakes, summary and self-checks;
  - the code shown is the project's own, verbatim (masked secrets stay masked);
  - every citation is validated.
- **Quality checks:** a lesson must have its key sections and must teach from the topic's own code. Otherwise it is regenerated once, and if that fails the previous lesson is kept.
- **Opening and finishing:** opening a lesson marks the topic in progress; Mark complete has Undo. Simpler/Deeper regenerates the lesson at another depth.
- **Prefetch:** the next lesson is prepared in the background (if enabled) and steps aside the moment you ask the AI for something.
- **Evaluated** (MODEL_EVALUATION Run #6): 14/14 live lessons complete with all parts and the project's own code. Displayed citations are always valid; raw validity is 0.97. Median 5.6 s to the first text, 35 s in total. The expert checklist is pending at G7.

## Working since Phase 6 (v0.1.0-alpha): Code Deep Dive and tutor
- **Code workspace** (`/projects/{id}/code`, replaces the Files page; old links redirect):
  - file tree, outline, tabs and breadcrumb;
  - a read-only Monaco editor, bundled locally (no CDN), with masked secrets;
  - "✦ Explain" code lenses, a selection toolbar, an editor context menu and Ctrl/Cmd-click go-to-definition.
- **Explain:**
  - a streamed, grounded explanation of a file, symbol, selected lines (up to 400) or a concept, at your depth;
  - every citation is validated before it is shown, and citation chips highlight and open the lines;
  - "Related code" comes from the analysis, with confidence, along with the sources used;
  - limited-evidence and possibly-outdated notices, Stop (keeps the partial answer), Regenerate and Copy;
  - links into your learning path.
- **Tutor:**
  - a project conversation (Chat tab and a full Tutor page) that rewrites follow-up questions into a search;
  - it cites code, flags limited evidence, and can be cleared.
- **Info tab:** deterministic symbol facts (annotations, roles, routes, relations with confidence). It works without AI.
- **Overview AI summary:** generated from the Overview's facts and README, with citations. When Ollama is down it explains why, and the rest of the Overview keeps working.
- **Evaluated:** MODEL_EVALUATION Run #5. Displayed citations are always valid. With gemma3:4b: fact coverage 1.00, 22/22 complete answers, median first content 5.0 s. qwen3:4b returned empty answers for explanations and chat; that's now an explicit error with a hint, and the routing decision is pending at G6.
- **Defaults:** explanations and chat use gemma3:4b (G6). **Open:** human ratings in `docs/qa/G6_REVIEW_SHEET.md`, to finish before v1.0.

## Working since Phase 5 (in progress): learning paths
- **Onboarding** (one short form): experience level, familiarity with each detected technology, an optional goal and focus folders.
- **Generation:** concepts are found deterministically in the code (29 catalogue rules for Spring, JPA, React, Next.js, Express, NestJS, TypeScript and testing). The local lesson model plans modules and writes topics as schema-checked JSON.
- **Validation and repair:** unknown concepts are dropped, every anchor is checked against the index (or the topic is labelled a "General concept"), difficulty and time are clamped, prerequisite cycles are removed and the order respects prerequisites, topics about technologies you know well are optional, and focus folders come first. A failed generation never replaces your current path.
- **Learning Map:** modules as lanes, prerequisites highlighted on hover, a details panel with objectives and links into your code, Mark complete / Skip / Reset with undo, a list view, and recommended next.
- **Regenerating** asks for confirmation. The old path stays readable in Path history with its progress.
- **Not yet:** lessons and quizzes for topics (Phases 7–8).

## Working since Phase 2: local AI

Requires Ollama on the host (`ollama serve`) with the default models: `qwen3:4b`, `qwen2.5:7b`, `gemma3:4b`, `llama3.2:3b`, `bge-m3`.

- **`ai` module** (backend), used by every later AI feature through `AiGateway`:
  - generate / stream / structured JSON (schema in Ollama's `format`, validation, one repair) / embed / cancel;
  - routing per task with disclosed fallback (never for embeddings);
  - a generation gate (1 at a time by default, interactive before background);
  - memory policy: BALANCED / LOW_MEMORY / PERFORMANCE, unloads only models CodeMentor loaded, memory-ceiling and CPU-offload warnings;
  - versioned prompt templates (JMustache);
  - metadata-only generation log (no prompt or response text).
- **Model discovery:** capabilities, reasoning behaviour (qwen3:4b always reasons), memory estimate per model, embedding dimension verified with a real embed call (bge-m3: 1024).
- **AI API** (API_CONTRACTS §10): status, models (+refresh, loaded, unload), connection (+test, non-local confirmation), routing (bulk and per task), runtime, settings (+reset), health check, `POST /generations/{id}/cancel`. Optimistic `If-Match` versions.
- **UI:**
  - Settings › **AI & models** (connection, installed models, routing with compatible models only, health check, resources, loaded models).
  - Settings › **Privacy & data**.
  - **AI status pill** in the top bar.
  - **AI status card** on the dashboard.
  - Persistent banner when Ollama isn't on this computer.
  - `useAiAvailability` for degraded mode in later features.
- **Evaluation:** [MODEL_EVALUATION.md](MODEL_EVALUATION.md) run #1 (latency, memory, reasoning cost, JSON validity) and live verification of Ollama behaviour (`./mvnw verify -Plive-ai`).
- **No AI-generated learning content yet:** explanations, lessons and quizzes use this module from Phase 6 on.

## Working since Phase 1

### Run locally
- `./scripts/setup-env.sh` → `docker compose up -d db` → `./mvnw spring-boot:run` → `pnpm dev`, or the full Docker stack with `docker compose --profile app up -d --build` ([SETUP.md](SETUP.md)).
- PostgreSQL 17.12 + pgvector 0.8.7 (image pinned by digest). The backend connects as a non-superuser role. Flyway migrations `V001` (platform) and `V002` (jobs).

### Backend (Spring Boot 4.2, Java 21)
- **Modular monolith:** modules `shared`, `security`, `observability`, `jobs`, with boundaries verified by Spring Modulith in the test suite.
- **Typed configuration** (`codementor.*`) validated at startup (invalid values fail fast with a clear message).
- **Error model:** RFC 9457 Problem Details with stable `code`, `correlationId`, `retryable`, and field errors. No stack traces in responses. Unexpected errors recorded in `error_event` (metadata only).
- **Logging:** console + rolling file in the data directory, correlation/job IDs in every line, secret-pattern masking.
- **Local-exposure protections:** loopback binding, Host allow-list (DNS-rebinding defence), CORS limited to the frontend origin, `X-CodeMentor-Client` header required on mutating requests, security headers.
- **Health & system info:** `/actuator/health|info|metrics`, `GET /api/v1/system/info` (version, data directory, PostgreSQL/pgvector versions, telemetry off, network destinations), `GET /api/v1/system/errors`. Startup fails if pgvector is missing or older than 0.8.0.
- **Jobs platform** (used by Phases 3–8): persistent registry, bounded executor, progress/stage/counters, SSE event stream, cooperative cancellation, resume for resumable handlers, restart recovery (in-flight → `INTERRUPTED`), job log with cursor pagination. API: `GET /api/v1/jobs`, `/jobs/{id}`, `/jobs/{id}/events`, `/jobs/{id}/log`, `POST /jobs/{id}/cancel|resume`. No feature submits jobs yet (first one: import in Phase 3).
- **OpenAPI 3.1** at `/api/v1/openapi.json`, snapshot committed as `backend/openapi.json` and checked for drift by a test.

### Frontend (Next.js 16, React 19, TypeScript strict)
- **Design system:** Graphite (dark, default) and Paper (light) tokens per DESIGN_SYSTEM.md. WCAG AA contrast verified by an automated test for every text, border, focus and syntax pair. Self-hosted Inter and JetBrains Mono (no network font fetches). Themed shadcn/ui (Radix) primitives.
- **App shell:** sidebar (expanded ≥ 1280 px with persisted collapse, icon rail at 1024–1279 px, drawer below 1024 px), top bar with breadcrumbs, backend connectivity indicator, theme menu, skip link, focus moved to the page heading after navigation.
- **Screens:**
  - **Dashboard foundation:** live installation and privacy facts from the backend, with loading, error and retry states.
  - **Settings › Appearance:** Dark / Light / System.
  - **Not-found and error pages.**
  - **Backend-unreachable banner** with automatic retry (E23).
- **Common components:** EmptyState, ErrorState (with correlation-ID details), StatusBadge, ConfirmDialog (typed confirmation), CopyCommand, JobProgress, AiLabel, QueryState, PageHeader.
- **API layer:** typed client generated from the OpenAPI snapshot. Sends client and correlation headers. Maps Problem Details to `ApiError`. Incremental SSE parser for streaming endpoints.
- **Security headers:** CSP (self + local backend only), `X-Frame-Options: DENY`, `nosniff`, `no-referrer`.
- **Dev-only component gallery** at `/dev/gallery` (404 in production builds).

### Quality gates, Phase 3 (all green on 2026-11-29)
| Check | Result |
|---|---|
| Backend `./mvnw verify` | 173 unit + 69 integration tests (6 live-AI skipped by default), Spotless, Modulith, OpenAPI snapshot, **JaCoCo gate** (security classes ≥ 90 % lines, overall 90.2 %). Passing |
| Frontend `pnpm lint && pnpm typecheck && pnpm test` | 110 tests. Passing |
| Frontend `pnpm test:e2e` | 41 Playwright tests at 3 viewports incl. axe. Passing, no hydration errors |
| Frontend `pnpm build` | Production build passing (shell parts that need the URL stream in behind Suspense) |
| Live e2e against real backend | 3/3 incl. real ZIP import and zip-slip rejection |
| Manual: real public GitHub import | `octocat/Hello-World` imported, commit SHA recorded |

### Quality gates, Phase 2 (all green on 2026-11-29)
| Check | Result |
|---|---|
| Backend `./mvnw verify` | 44 unit tests + 49 integration tests (incl. 22 AI ITs against a fake Ollama), Spotless, Modulith, OpenAPI snapshot. Passing |
| Backend `./mvnw verify -Plive-ai` (real Ollama 0.40.11) | OllamaLiveAiIT 5/5, ModelEvaluationLiveAiIT 1/1. Passing |
| Frontend `pnpm lint && pnpm typecheck && pnpm test` | 94 tests. Passing |
| Frontend `pnpm test:e2e` | 35 Playwright tests at 3 viewports incl. axe. Passing |
| Live UI against real backend + Ollama | `e2e/live.spec.ts` 2/2. Passing |

### Quality gates, Phase 1 (all green on 2026-11-29)
| Check | Result |
|---|---|
| Backend `./mvnw verify` | 17 unit tests + 27 integration tests (Testcontainers pgvector), Spotless, Modulith verification. Passing |
| Frontend `pnpm lint && pnpm typecheck && pnpm test` | 71 tests (components, hooks, API client, SSE parser, token contrast, axe). Passing |
| Frontend `pnpm test:e2e` | 23 Playwright tests at 1280×720, 1024×768, 768×1024 incl. axe WCAG 2.1 AA scans with real colour contrast. Passing (4 screenshot-only cases skipped by design at non-target sizes) |
| Live smoke test | Production frontend + real backend + Compose DB in Chromium. Passing (only local hosts contacted) |
| Full Docker stack (`docker compose --profile app up`) | db + backend + frontend healthy on 127.0.0.1. Live browser smoke test passing |
| `pnpm audit --prod --audit-level high` | No known vulnerabilities |

## Known limitations / open items
- **Phase 3:**
  - No analysis yet, so projects show files only: no overview, symbols or search.
  - Not yet implemented: GitHub `Idempotency-Key`; following API redirects for renamed repositories; the `Retry-After` header.
  - Private repositories aren't supported (MVP decision; SEC §5.3).
  - Re-analysis exists (`POST /analysis`); changing focus folders before it is not built yet.
- **Phase 2:**
  - **Routing defaults are under review (G2a).** qwen3:4b, the default for chat, explanations, lessons and quizzes, reasons before every answer. Its first answer token takes 15.5 s, and it produced no valid JSON within the routed budget. Proposals are in MODEL_EVALUATION.md; defaults are unchanged until the owner decides.
  - Quality of AI output isn't measured yet (datasets arrive with Phases 6–8).
  - Background embedding pauses while an interactive generation runs or waits (P4-18).
  - The Privacy page has no "clear caches" or per-project sizes yet (nothing to clear before P3/P4).
- **Phase 4:**
  - JS/TS analysis is syntactic: no type inference. Calls on untyped receivers stay unresolved. Functions nested inside functions and object-literal methods aren't separate symbols. Nest `@Module` import arrays aren't relations yet.
  - Embedding runs as its own background job after the import; the pipeline runs one job at a time, so a long embedding run queues the next import behind it.
  - Similarity floor (0.40) and fusion weights were checked on one small fixture (25 chunks); re-check on a larger project in M5.
  - `POST /analysis` has no Idempotency-Key yet (a duplicate gets 409 while the first runs).
- **No learning features yet:** import, analysis and learning arrive in Phases 3–9. The sidebar lists only implemented sections (Dashboard, Settings) by design, with no placeholders.
- **Deferred from Phase 1:**
  - JSON log format (optional, SYSTEM_ARCHITECTURE §7.1). Logs are human-readable text.
  - Command palette (⌘K) and keyboard shortcut sheet. Postponed until there's content to navigate (files, symbols, projects), so they aren't empty shells.
  - `workspace` module. Created in Phase 3 with its first real code (PathGuard).
  - Spring Modulith event-publication table. Moved to migration `V021` in Phase 3, where domain events start (DATABASE_DESIGN §11).
  - OWASP dependency check for Maven (needs an NVD API key). The CI audit currently covers frontend dependencies and secrets.
- The Next.js CSP allows `'unsafe-inline'` scripts (needed for hydration and the theme script without per-request nonces). External script origins are still blocked.
- The rail tooltips' hover behaviour isn't asserted in headless Chromium. The keyboard-focus path is tested.
- **Pending owner decisions:**
  - FR-157 (global learning navigation).
  - PRD questions Q1–Q8.
  - 8 GB laptop support.
  - See STATUS_TRACKER §2.
- **Ollama facts measured 2026-11-29:** version 0.40.11, five models installed. `qwen3:4b` can't disable thinking. bge-m3 output verified at 1024 dimensions, L2-normalised. Items marked [Verify M2] in `ai/MODEL_ROUTING.md` need tests in Phase 2.
