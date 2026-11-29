# CodeMentor AI — Definition of Done

Version 1.0 · 2026-11-29 · Applies to every task in [TASK_BACKLOG.md](TASK_BACKLOG.md). Consolidates and supersedes TESTING_STRATEGY §14.

DoD is layered: a **task** is done when §1 (+ any applicable §2–§3 checklists) holds. A **phase** is done when §4 holds. A **release** when §5 holds. "Done" means verified, not "code written".

## 1. Task DoD (always)
- [ ] Implements exactly the task's scope. References its task ID and requirement IDs (FR/NFR/AC) in code comments only where non-obvious, and always in the commit message.
- [ ] Lives in the owning module. No new cross-module dependency unless added to BACKEND_ARCHITECTURE §2.1 in the same change. Modulith verification passes.
- [ ] **Tests written and passing**: unit tests for logic, integration tests for persistence/HTTP, component tests for UI (TESTING_STRATEGY §2). Matching `AC-*` tests are named after the AC.
- [ ] `./mvnw verify` green (backend touched). `pnpm lint && pnpm typecheck && pnpm test` green (frontend touched). CI green after push.
- [ ] No placeholder UI, mock data, or TODO stubs reachable in product code (MVP_SCOPE §1.4). Test doubles live only under test directories.
- [ ] No secrets, credentials, or sample real data committed.
- [ ] Docs updated in the same change where behaviour, API, schema, or configuration changed (see §2). `STATUS_TRACKER.md` updated.
- [ ] Committed and pushed to `main` with a Conventional Commit message: `type(scope): summary [TASK-ID] FR-…`.

## 2. Change-type checklists (apply when relevant)

### 2.1 API change
- [ ] Matches `api/API_CONTRACTS.md` (or the contract is updated in the same commit).
- [ ] OpenAPI snapshot regenerated. Frontend types regenerated. Type check passes.
- [ ] Validation, Problem Details error codes (catalogue §11.3), and pagination follow API standards (§2).
- [ ] Mutating endpoint requires `X-CodeMentor-Client`. Covered by a test.

### 2.2 Database change
- [ ] New Flyway migration (never edit an applied one). Naming per DATABASE_DESIGN §12.
- [ ] Matches `database/DATABASE_DESIGN.md` (or the doc is updated). FK delete rules and indexes per INDEXING_STRATEGY.
- [ ] Migration test on an empty DB. Upgrade path considered. No destructive change without owner approval.

### 2.3 UI change
- [ ] Uses design tokens/components only (no hard-coded colours or sizes outside tokens).
- [ ] Loading, empty, and error states implemented and tested (SCREEN_SPECIFICATION S10 codes listed in the task).
- [ ] Keyboard operable, visible focus, labels/ARIA. jest-axe clean.
- [ ] Verified at 1280×720 (and responsive breakpoints listed in UX §8 where layout changes).
- [ ] Copy follows DESIGN_SYSTEM §4. Status never conveyed by colour alone.

### 2.4 AI feature
- [ ] Context built via `grounding` (evidence blocks, escaping, budgets). No untrusted text in the system message.
- [ ] Output validated: schema (structured) or sections (Markdown). Citations/anchors/excerpts validated. **No invalid reference can reach the UI** (adversarial stub test).
- [ ] Bounded retries per AI_PIPELINE §6. Failures leave previous artefacts intact.
- [ ] Model selected via `ModelRouter`. Availability checked first. Fallback disclosed.
- [ ] Streaming endpoints support cancel. Generation gate is used.
- [ ] `ai_generation_log` metadata recorded. No prompt/response text logged by default.
- [ ] Prompt template versioned with snapshot + budget tests.
- [ ] Live check run on the owner's machine (or scheduled in the phase evaluation task) and noted.

### 2.5 Security-relevant change
- [ ] Untrusted input validated at the boundary. File access via PathGuard only.
- [ ] No process execution, no script engines, no string-concatenated SQL (ArchUnit passes).
- [ ] Adversarial tests added/updated (TESTING_STRATEGY §10). Coverage ≥ 90% on security packages.
- [ ] No new outbound network destination (or SECURITY_ARCHITECTURE §11 updated with owner approval).

### 2.6 Performance-sensitive change
- [ ] Bounded memory/threads. Batch sizes configurable.
- [ ] Measured against the relevant NFR when it touches pipeline, retrieval, or generation paths (numbers in the commit or phase notes).

## 3. Documentation DoD
- [ ] README accurate for anything a user or developer can now do differently.
- [ ] `docs/IMPLEMENTATION_STATUS.md` lists newly working features and known limitations.
- [ ] Specs reflect reality: any deviation from PRD/architecture/design/AI/DB/API docs is either fixed in code or recorded in the spec (with a short "Changed on <date> because …" note).
- [ ] New decisions with trade-offs get an ADR entry (SYSTEM_ARCHITECTURE §8).

## 4. Phase DoD
- [ ] All non-conditional tasks of the phase are Done (conditional tasks resolved: built or explicitly skipped with a reason).
- [ ] All PRD acceptance criteria assigned to the phase (PHASE_BREAKDOWN) pass in CI (or are marked *manual* and checked).
- [ ] Phase evaluation/measurement tasks completed (AI metrics, retrieval, performance as listed).
- [ ] No open defects of severity "high" in the phase's scope. Lower-severity issues are logged in STATUS_TRACKER.
- [ ] Demo checklist run on the real stack (with real Ollama for AI phases).
- [ ] **Phase report** delivered to the owner: what was implemented, files changed, architecture decisions, tests run + results, known limitations, next phase.
- [ ] Owner approval recorded in STATUS_TRACKER (gate). Tag `phase-N-done` pushed.

## 5. Release DoD (`v0.1.0-alpha`, `v0.2.0-beta`, `v0.3.0-rc`, `v1.0.0`)
- [ ] All phase DoDs included in the release are met.
- [ ] Full test suite green: unit, integration, E2E (stub Ollama), plus the live smoke checklist with real Ollama.
- [ ] Security checks: dependency audit (no high), gitleaks clean, egress test passes (from `v0.3.0-rc`).
- [ ] Release notes / changelog: features, known limitations, required models, upgrade notes.
- [ ] Data safety: upgrade from the previous release's schema tested with seed data (from `v0.2.0-beta`).
- [ ] `v1.0.0` only: PRD MVP success criteria assessed (PRD §3). Accessibility, responsive, and error-state audits complete. User guide published. Final evaluation report.
- [ ] Owner approval. Tag pushed.

## 6. Definition of Ready (before starting a task)
- [ ] Dependencies Done (STATUS_TRACKER).
- [ ] Spec references exist and are unambiguous. If not, clarify or update the spec first.
- [ ] Size ≤ L (else split).
- [ ] Verification ("Done when") is concrete.
