# Implementation Status

Last updated: 2026-11-29

Task-level progress, gates, and pending decisions are tracked in **[roadmap/STATUS_TRACKER.md](roadmap/STATUS_TRACKER.md)**. This file summarises what works for users and developers.

| Phase | Status |
|---|---|
| P0 Project preparation | ✅ All 6 tasks done (incl. development standards and setup guide) |
| P1 Application foundation | ✅ Implemented and verified. **Awaiting owner review (gate G1)** |
| P2–P10 | ⬜ Not started |

## Working today (Phase 1)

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

### Quality gates (all green on 2026-11-29)
| Check | Result |
|---|---|
| Backend `./mvnw verify` | 17 unit tests + 27 integration tests (Testcontainers pgvector), Spotless, Modulith verification. Passing |
| Frontend `pnpm lint && pnpm typecheck && pnpm test` | 71 tests (components, hooks, API client, SSE parser, token contrast, axe). Passing |
| Frontend `pnpm test:e2e` | 23 Playwright tests at 1280×720, 1024×768, 768×1024 incl. axe WCAG 2.1 AA scans with real colour contrast. Passing (4 screenshot-only cases skipped by design at non-target sizes) |
| Live smoke test | Production frontend + real backend + Compose DB in Chromium. Passing (only local hosts contacted) |
| Full Docker stack (`docker compose --profile app up`) | db + backend + frontend healthy on 127.0.0.1. Live browser smoke test passing |
| `pnpm audit --prod --audit-level high` | No known vulnerabilities |

## Known limitations / open items
- **No product features yet:** import, analysis, AI and learning arrive in Phases 2–9. The sidebar lists only implemented sections (Dashboard, Settings) by design, with no placeholders.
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
