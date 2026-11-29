# CLAUDE.md — CodeMentor AI

Full instructions: `docs/PROJECT_INSTRUCTIONS.md` (authoritative). Requirements: `docs/product/PRD.md` (FR/NFR/AC IDs). Scope: `docs/product/MVP_SCOPE.md`; don't build anything outside it without the owner's approval. Architecture: `docs/architecture/` (start with `SYSTEM_ARCHITECTURE.md`); keep module dependencies acyclic as drawn in `BACKEND_ARCHITECTURE.md` §2.1. AI: follow `docs/ai/` (it overrides `architecture/AI_ARCHITECTURE.md` where they differ). Never assume Ollama behaviour beyond what `docs/ai/MODEL_ROUTING.md` marks [Doc]/[Measured]; items marked [Verify M2] need a test first. Schema: `docs/database/DATABASE_DESIGN.md` (migrations follow its §12 conventions; never edit applied migrations). API: `docs/api/API_CONTRACTS.md` (keep the OpenAPI snapshot in sync). UI: follow `docs/design/` (tokens in `DESIGN_SYSTEM.md`, screens in `SCREEN_SPECIFICATION.md`, including its implementation checklist). Items marked **[Proposal]** are not approved scope yet. Read these plus `docs/roadmap/` and `docs/IMPLEMENTATION_STATUS.md` before starting work. Reference requirement IDs in tests and commits.

## Non-negotiables
- Work one phase at a time (`docs/roadmap/IMPLEMENTATION_ROADMAP.md`). Pick tasks from `docs/roadmap/TASK_BACKLOG.md` whose dependencies are done, follow the task protocol (roadmap §6.1) and `docs/roadmap/DEFINITION_OF_DONE.md`, and update `docs/roadmap/STATUS_TRACKER.md` with every task commit. After each phase, report: what was implemented, files changed, architecture decisions, tests run, results, known limitations, next milestone. **Stop at the phase gate and wait for the owner's approval before starting the next phase.**
- Commit and push all work to `origin main` (https://github.com/Limhai12-OB/CodeMentor-AI).
- No mock data or placeholder buttons in product features. Don't say something works unless it's implemented and tested.
- Imported repositories are untrusted: never execute them, guard every path, keep secrets out of AI indexing. See `docs/architecture/SECURITY_ARCHITECTURE.md`.
- AI output must be grounded: every file/symbol reference is checked against the index before it's shown.
- Keep `README.md`, `docs/IMPLEMENTATION_STATUS.md` and `docs/roadmap/STATUS_TRACKER.md` up to date in the same change as the code.
- Commit messages: Conventional Commits with task and requirement IDs, e.g. `feat(ingestion): safe zip extraction [P3-04] FR-003`.

## Layout
- `backend/` — Spring Boot 4.2 (Java 21, Maven wrapper `./mvnw`), modular monolith (Spring Modulith). Modules so far: `shared`, `security`, `observability`, `jobs`.
- `frontend/` — Next.js 16 + TypeScript + Tailwind 4 + shadcn/ui (pnpm). Next.js 16 differs from older versions: read `frontend/node_modules/next/dist/docs/` before using unfamiliar APIs (Cache Components is on; previously visited routes stay mounted but hidden).
- `docker-compose.yml` — PostgreSQL 17 + pgvector (digest-pinned) and an optional `app` profile. Ollama runs on the host.
- `docs/` — specs, architecture, roadmap, testing, status. Setup: `docs/SETUP.md`. Conventions: `docs/DEVELOPMENT_STANDARDS.md`.

## Checks (run before every commit that touches code)
- Backend: `cd backend && ./mvnw spotless:apply && ./mvnw verify` (Docker must be running for Testcontainers)
- Frontend: `cd frontend && pnpm format && pnpm lint && pnpm typecheck && pnpm test` (+ `pnpm test:e2e` for UI changes)
- API change: `./mvnw verify -Dopenapi.update=true`, then `cd frontend && pnpm gen:api`, and commit both
