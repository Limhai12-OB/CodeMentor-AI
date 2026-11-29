# CLAUDE.md — CodeMentor AI

Full instructions: `docs/PROJECT_INSTRUCTIONS.md` (authoritative). Requirements: `docs/product/PRD.md` (FR/NFR/AC IDs). Scope: `docs/product/MVP_SCOPE.md`; don't build anything outside it without the owner's approval. Architecture: `docs/architecture/` (start with `SYSTEM_ARCHITECTURE.md`); keep module dependencies acyclic as drawn in `BACKEND_ARCHITECTURE.md` §2.1. AI: follow `docs/ai/` (it overrides `architecture/AI_ARCHITECTURE.md` where they differ). Never assume Ollama behaviour beyond what `docs/ai/MODEL_ROUTING.md` marks [Doc]/[Measured]; items marked [Verify M2] need a test first. Schema: `docs/database/DATABASE_DESIGN.md` (migrations follow its §12 conventions; never edit applied migrations). API: `docs/api/API_CONTRACTS.md` (keep the OpenAPI snapshot in sync). UI: follow `docs/design/` (tokens in `DESIGN_SYSTEM.md`, screens in `SCREEN_SPECIFICATION.md`, including its implementation checklist). Items marked **[Proposal]** are not approved scope yet. Read these plus `docs/ROADMAP.md` and `docs/IMPLEMENTATION_STATUS.md` before starting work. Reference requirement IDs in tests and commits.

## Non-negotiables
- Work one milestone at a time (see `docs/ROADMAP.md`). After each milestone, report: what was implemented, files changed, architecture decisions, tests run, results, known limitations, next milestone. **Stop and wait for the owner's approval before starting the next milestone.**
- Commit and push all work to `origin main` (https://github.com/Limhai12-OB/CodeMentor-AI).
- No mock data or placeholder buttons in product features. Don't say something works unless it's implemented and tested.
- Imported repositories are untrusted: never execute them, guard every path, keep secrets out of AI indexing. See `docs/architecture/SECURITY_ARCHITECTURE.md`.
- AI output must be grounded: every file/symbol reference is checked against the index before it's shown.
- Keep `README.md` and `docs/IMPLEMENTATION_STATUS.md` up to date in the same change as the code.

## Layout
- `backend/` — Spring Boot (Java 21, Maven wrapper `./mvnw`), modular monolith (Spring Modulith).
- `frontend/` — Next.js + TypeScript + Tailwind + shadcn/ui (pnpm).
- `docker-compose.yml` — PostgreSQL + pgvector. Ollama runs on the host (GPU/Metal access).
- `docs/` — specs, architecture, roadmap, testing, status.

## Checks (run before every commit that touches code)
- Backend: `cd backend && ./mvnw verify`
- Frontend: `cd frontend && pnpm lint && pnpm typecheck && pnpm test`
