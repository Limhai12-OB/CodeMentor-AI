# CodeMentor AI — Roadmap, Risks & Dependencies

Status: draft v1 (Milestone 0), 2026-11-29.

Requirements, acceptance criteria (`AC-*`) and scope are defined in [`product/PRD.md`](product/PRD.md) and [`product/MVP_SCOPE.md`](product/MVP_SCOPE.md). A milestone is accepted when its PRD acceptance criteria pass.

Each milestone ends with: all checks green, docs updated, commit + push, a milestone report, and **owner approval before the next milestone starts**.

## Milestones

| # | Milestone | MVP items | Depends on |
|---|---|---|---|
| M0 | Planning & specifications | — | — |
| M1 | Foundation: skeleton, database, CI checks | — | M0 |
| M2 | Local AI: Ollama config, model routing, health | 15, 16, 17 | M1 |
| M3 | Secure project import & file explorer | 1, 2, 4 | M1 |
| M4 | Repository analysis & project overview | 3, 7 | M3 |
| M5 | Indexing & semantic search | 5, 6 | M2, M4 |
| M6 | Code Deep Dive, grounded explanations, tutor chat | 10, 11 | M5 |
| M7 | Learning paths, modules, topics, lessons | 8, 9 | M5, M6 |
| M8 | Quizzes & answer evaluation | 12, 13 | M7 |
| M9 | Progress tracking & dashboard | 14 | M8 |
| M10 | Hardening, polish, E2E, model evaluation, release | 18 + all | M9 |

### M0 — Planning & specifications ✅ (this milestone)
Deliverables: `product/PRD.md`, `product/USER_PERSONAS.md`, `product/USER_STORIES.md`, `product/MVP_SCOPE.md`, `architecture/*.md` (8 documents), `design/*.md` (4 documents), `ai/*.md` (7 documents), `database/*.md` (3), `api/API_CONTRACTS.md`, `ROADMAP.md`, `IMPLEMENTATION_STATUS.md`, `CLAUDE.md`, README.

### M1 — Foundation
- Monorepo layout. `backend/`: Spring Boot, Java 21, Maven wrapper, Spring Modulith, Flyway, springdoc-openapi, Actuator, problem-details error handling, CORS/security baseline (loopback bind).
- `docker-compose.yml` with pinned `pgvector/pgvector` image. `vector` extension enabled by the first migration.
- `frontend/`: Next.js (App Router), TypeScript strict, Tailwind, shadcn/ui, TanStack Query, ESLint, Vitest. **Visual foundation** per `design/SCREEN_SPECIFICATION.md` §2.1: design tokens (dark default + light) with an automated contrast test, themed primitives, app shell (global sidebar with expanded/rail/drawer, top bar, theme toggle, AI/jobs indicator slots), common state components, dev-only component gallery.
- API type generation pipeline (OpenAPI → TS).
- `Makefile` (or `scripts/`) for `dev`, `check`, `test`. GitHub Actions workflow running backend + frontend checks.
- **Accept when**: `./mvnw verify` passes (incl. Testcontainers DB test and Modulith verification); `pnpm lint typecheck test build` passes; the app shell loads and shows backend health from a real endpoint; CI is green.

### M2 — Local AI
- Ollama client (chat, stream, structured JSON, embed, tags, ps), `ModelRouter`, settings persistence, generation concurrency limit.
- Health endpoint + Settings page: URL config, installed model list, per-task model assignment, "Run health check" with per-model latency, global status pill, degraded-mode messaging.
- Initial model smoke evaluation script (latency + JSON-schema compliance per model) → `docs/MODEL_EVALUATION.md`.
- Verify every item marked **[Verify M2]** in `ai/MODEL_ROUTING.md` / `ai/AI_PIPELINE.md` §9 with tests against real Ollama: error body format, mid-stream errors, server-side stop on client disconnect, qwen3:4b thinking overhead, resident memory per model at 8k context. Record results and adjust routing defaults (`ai/AI_EVALUATION.md` §7).
- **Accept when**: unit tests with WireMock cover success/timeouts/missing model/invalid JSON. A tagged live test passes against local Ollama. The UI changes and persists model assignments, and health reflects reality when Ollama is stopped or started.

### M3 — Secure project import & file explorer
- `storage` (PathGuard, safe extraction), ZIP upload (multipart, streaming), GitHub public zipball import, ignore rules, binary detection, secret scanner, project list/delete (with confirmation), job framework + SSE progress.
- Explorer UI: lazy tree, Monaco read-only viewer, sensitive file masking.
- **Accept when**: malicious fixtures (zip-slip, absolute path, symlink, zip bomb, oversized, too many entries) are rejected with clear errors and leave no residue. Secret fixtures are detected. The GitHub URL validator rejects non-GitHub/SSRF-style inputs. A real public repo imports end-to-end.

### M4 — Repository analysis & project overview
- Parser spike (Tree-sitter JNI on macOS arm64 + Linux container) → decide primary vs fallback (record result in `architecture/SYSTEM_ARCHITECTURE.md` ADR-2 and `REPOSITORY_PROCESSING.md` §6).
- Language/technology detection with evidence, Java (JavaParser) and JS/TS analyzers, import resolution, dependency graph, entry points, key component ranking.
- Overview page: stack, structure, entry points, key components, React Flow graph. (AI narrative is added in M6 once the grounding contract exists.)
- **Accept when**: golden-file tests on fixture projects (Spring Boot app, Express app, Next.js app, mixed monorepo) match expected symbols/dependencies/technologies. NFR-001 is measured and reported.

### M5 — Indexing & semantic search
- Chunker, embedding pipeline (batched, resumable, cancellable), pgvector HNSW, FTS with identifier tokenisation, hybrid RRF search, atomic re-index.
- Search page with filters and result previews that jump into the explorer. Go-to-definition in the viewer.
- **Accept when**: a retrieval quality test set (~30 queries over fixture projects with expected files) meets a recall@10 target (≥ 0.8, tuned and recorded). Indexing progress and cancel work in the UI.

### M6 — Code Deep Dive & tutor
- Context builder, prompt templates, citation parser + validator, explanation endpoint (SSE streaming), depth control, project chat with sources, low-evidence handling, AI narrative on the Overview page.
- Deep Dive panel in the explorer (file / symbol / selection).
- **Accept when**: citation validator unit tests cover hallucinated paths/ranges. A grounding evaluation (sample of explanations, automated check that 100% of displayed citations resolve) passes. Manual review of quality on fixture projects is documented.

### M7 — Learning paths
- Onboarding form (familiarity per detected technology, goal), path generation (structured JSON, anchor validation, regeneration), on-demand lessons with citations, lesson actions.
- Learn UI: path overview, module/topic navigation, lesson reader with code anchors.
- **Accept when**: generated paths for each fixture project pass schema + anchor validation. A generation failure leads to a usable error/retry, not a broken page.

### M8 — Quizzes & evaluation
- Quiz generation + validation, deterministic grading, LLM rubric grading for short answers, attempts, retake.
- Quiz UI with immediate feedback and links to the source.
- **Accept when**: the grading unit tests pass. An evaluation consistency check (same answer graded 3× within tolerance) is recorded. Invalid generated questions are filtered.

### M9 — Progress tracking
- Topic status transitions, mastery estimates, review suggestions, dashboard.
- **Accept when**: progress reflects lesson/quiz events correctly (integration tests) and survives restart.

### M10 — Hardening & release
- Playwright E2E for the core journey, accessibility pass, responsive pass at 1280×720, error-state audit, performance check against NFRs, full `docker compose --profile app` stack, model evaluation report finalised, README/user guide, `v0.1.0` tag.

## Risks

| # | Risk | Likelihood | Impact | Mitigation |
|---|---|---|---|---|
| R1 | Tree-sitter JNI binding fails on some platform or grammar versions mismatch | Medium | Medium | M4 spike first. SPI isolates it. Documented TS-compiler-API fallback. |
| R2 | Small local models (3–7B) produce weak or hallucinated teaching content or invalid JSON | High | High | Schema-constrained output + validation + repair retry. Strict grounding post-validation. Deterministic facts do the heavy lifting. Per-task model evaluation. Short, focused prompts. |
| R3 | 16 GB RAM: Postgres + JVM + Next.js dev + 7B model → swapping | Medium | High | Generation semaphore, `keep_alive` control, qwen3:4b default, qwen2.5:7b only for evaluation, JVM heap cap, documented resource profile. |
| R4 | Embedding large repos with bge-m3 is slow | Medium | Medium | Background, resumable, progress + ETA. Skip ignored/generated files. Analysis & keyword search usable before embeddings finish. |
| R5 | Prompt injection via repository content | Medium | Low–Med | No tools/side effects for the LLM. Delimited data blocks. Output validation. Sanitised rendering. |
| R6 | Secret scanner false negatives | Medium | High | Layered filename + pattern + entropy rules. Conservative masking. Tests with real-world token formats. Docs say it's best-effort. |
| R7 | qwen3 "thinking" output interferes with JSON/latency | Medium | Low | Control `think` per task via the router. Strip reasoning blocks. Cover in tests. |
| R8 | GitHub API rate limits (60 req/h unauthenticated) | Low | Low | Only 1–2 calls per import. Clear error message. Optional token is future scope. |
| R9 | Scope creep toward "future extensions" | Medium | Medium | Roadmap gating and owner approval per milestone. |
| R10 | Version churn (Spring Boot / Next.js majors) | Low | Low | Pin exact versions in M1. Upgrade deliberately. |

## Dependencies

**Runtime / host (already present on the reference machine):** Docker 29.x, Java 21 (OpenJDK 21.0.13), Node 24, pnpm, Ollama + models (qwen3:4b, qwen2.5:7b, gemma3:4b, llama3.2:3b, bge-m3). Ollama must be running (`ollama serve` or the app) for AI features. Maven is not installed; the project uses the Maven wrapper.

**Backend libraries (planned):** Spring Boot (web, validation, data-jpa, security, actuator), Spring Modulith, Flyway (+ postgresql module), PostgreSQL JDBC, pgvector-java, springdoc-openapi, JavaParser, java-tree-sitter (bonede) + JS/TS grammars, networknt json-schema-validator, Testcontainers, WireMock, ArchUnit (via Modulith), AssertJ.

**Frontend libraries (planned):** Next.js, React, TypeScript, Tailwind CSS, shadcn/ui (Radix), TanStack Query, @monaco-editor/react, @xyflow/react (React Flow), react-markdown + rehype-sanitize, lucide-react, openapi-typescript, Vitest + Testing Library, Playwright, ESLint.

**External services:** none required. GitHub (`api.github.com`, `codeload.github.com`) only when the user imports by URL.
