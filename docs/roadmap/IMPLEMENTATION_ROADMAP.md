# CodeMentor AI — Implementation Roadmap

Version 1.0 · 2026-11-29 · **Authoritative delivery plan.** Supersedes `docs/ROADMAP.md` (M0 draft). Companions: [PHASE_BREAKDOWN.md](PHASE_BREAKDOWN.md) · [TASK_BACKLOG.md](TASK_BACKLOG.md) · [DEFINITION_OF_DONE.md](DEFINITION_OF_DONE.md) · [STATUS_TRACKER.md](STATUS_TRACKER.md)

## 1. Principles
1. **Progressive delivery.** Every phase ends with working, demonstrable functionality on the real stack. There are no "big bang" integration phases.
2. **Vertical slices.** Each phase cuts through DB → backend → API → UI → tests for its feature, instead of building all backends first.
3. **Small tasks.** Backlog tasks are sized for one focused coding-agent session (S ≈ ≤ 2 h, M ≈ 2–4 h, L ≈ 4–8 h, split if larger). Each task has spec references and a verifiable outcome.
4. **Test every step.** A task isn't done without its tests. A phase isn't done without its acceptance criteria (PRD `AC-*`).
5. **Specs are the contract.** Code follows PRD, architecture, design, AI, database, and API docs. Deviations update the spec in the same change (DEFINITION_OF_DONE §2).
6. **No premature features.** Only MVP scope (`product/MVP_SCOPE.md`). Phase 2+ features (coding exercises, flow tracing UI, private repos…) aren't started, and no placeholders are shown.
7. **Owner approval gates.** Each phase ends at a gate. The next phase starts only after approval (CLAUDE.md), unless the owner authorises autonomous execution.

## 2. Phase overview

| Phase | Name | Outcome (what works at the end) | PRD MVP items | Old milestone |
|---|---|---|---|---|
| **0** | Project preparation | Specs, standards, git/CI strategy, environment checklist | — | M0 |
| **1** | Application foundation | App shell with design system. Backend with modules, errors, logging, health. Postgres + pgvector via Compose. Migrations. CI green | (18 partial) | M1 |
| **2** | Ollama integration | AI settings page: connect, discover models, route tasks, health checks, embeddings proven. Undocumented Ollama behaviours verified | 15, 16, 17 | M2 |
| **3** | Project import | Import ZIP / public GitHub safely. Live status. Project list with metadata, basic file listing, sensitive files hidden | 1, 2 (4 partial) | M3 (import part) |
| **4** | Repository intelligence | **Java first, then JS/TS**: parsing, symbols, relations, chunking, embeddings, hybrid search, Project Overview (facts) | 3, 5, 6, 7 | M4 + M5 |
| **5** | Learning path | Onboarding → concept inventory → generated path (modules/topics/prereqs/difficulty/objectives) → Learning Map UI | 8, 9 | M7 (path part) |
| **6** | Code Deep Dive | Explorer + Monaco + selection → grounded, streamed explanations with citations, related symbols, tutor chat, overview narrative, links to topics | 4, 10, 11 | M3 (explorer) + M6 |
| **7** | Lessons | On-demand grounded lessons (verbatim excerpts), persistence/versioning, Lesson UI, topic progress | 9 | M7 (lesson part) |
| **8** | Practice Lab | Quiz generation + verification, all question types, hints, answering, grading with confidence, feedback, attempts | 12, 13 | M8 |
| **9** | Learning analytics | Progress, history, sessions, mastery bands, strengths/weak areas, recommendations, dashboard | 14 | M9 |
| **10** | Hardening & release | Security, performance, a11y, UX polish, E2E, docs, resource tuning → **v1.0.0 MVP** | 18 + all | M10 |

**Old milestone references** (`M2`, `M5`, … in architecture/AI/database docs) map to phases as in the last column. Database migration groups follow the phase that first needs the tables (e.g. `V060__learning` is split: path tables in Phase 5, lesson tables in Phase 7. See TASK_BACKLOG).

## 3. Sequence & dependencies

```mermaid
flowchart LR
    P0[P0 Preparation] --> P1[P1 Foundation]
    P1 --> P2[P2 Ollama]
    P1 --> P3[P3 Import]
    P3 --> P4J[P4a Java intelligence]
    P2 --> P4I[P4b Indexing + search]
    P4J --> P4I
    P4I --> P4O[P4c Overview]
    P4J --> P4T[P4d JS/TS intelligence]
    P4O --> P5[P5 Learning path]
    P4I --> P6[P6 Code Deep Dive]
    P5 --> P6
    P5 --> P7[P7 Lessons]
    P6 --> P7
    P7 --> P8[P8 Practice Lab]
    P8 --> P9[P9 Analytics]
    P9 --> P10[P10 Hardening]
    P4T --> P10
```
- **P2 and P3 can run in parallel** after P1 (independent modules). They're delivered sequentially by default, with one gate each.
- **P4d (JS/TS)** starts after Java analysis is proven and may run alongside P5–P6. It must be finished before P10. The Tree-sitter spike (P4-T01) is an explicit decision gate.
- **P6 depends on P5** only for "Find in learning path" links. The grounding module (citation/anchor validation) is built in P5 (anchors) and extended in P6 (citations).

## 4. Release train

| Release | After | What a user can do | Tag |
|---|---|---|---|
| **Foundation preview** | P2 | Open the app, configure Ollama, see models and health | `v0.0.1-foundation` |
| **Explore alpha** (first usable slice) | P6 (Java) | Import a Java project, read its overview, search it, explore files, get grounded explanations, chat with the tutor | `v0.1.0-alpha` |
| **Learn beta** | P8 | + learning path, lessons, quizzes with feedback | `v0.2.0-beta` |
| **MVP feature-complete** | P9 (+ P4d) | + progress analytics, recommendations, JS/TS projects | `v0.3.0-rc` |
| **MVP release** | P10 | Hardened, documented, evaluated | `v1.0.0` |

The **pilot study** (PRD §2.4) starts at `v0.2.0-beta` at the earliest, ideally `v0.3.0-rc`.

## 5. Checkpoints & approval gates

| Gate | When | Owner reviews | Evidence provided |
|---|---|---|---|
| **G0** | End of P0 | Standards, git strategy, environment checklist | Docs + this roadmap |
| **G1** | End of P1 | App shell look & feel (design system), CI | Screenshots both themes, CI run, test report |
| **G2a** (checkpoint) | Mid P2 | `[Verify M2]` results: error formats, disconnect behaviour, qwen3 thinking cost, memory | `docs/MODEL_EVALUATION.md` run #1 + proposed routing changes |
| **G2** | End of P2 | AI settings working with real Ollama | Demo checklist, tests |
| **G3** | End of P3 | Secure import incl. adversarial ZIPs | Security test report, demo with a real public repo |
| **G4a** (decision) | Start of P4d | Tree-sitter spike: go / fallback | Spike report (platforms, throughput, memory) |
| **G4** | End of P4 (Java) | Overview + search quality | Golden tests, retrieval metrics (recall@10), NFR-001 timing |
| **G5** | End of P5 | Learning path quality | Generated paths for fixtures, validation stats |
| **G6** | End of P6 | **Explore alpha** release decision | Grounding evaluation (100% valid displayed citations), manual quality review |
| **G7** | End of P7 | Lesson quality | DS-LES results, sample lessons |
| **G8** | End of P8 | **Learn beta** release + pilot go/no-go | Quiz/grading evaluation (G5 targets) |
| **G9** | End of P9 | Feature completeness vs PRD | AC coverage report (all MVP ACs) |
| **G10** | End of P10 | **v1.0.0** release | Full evaluation, performance, a11y, security reports, docs |

At every gate, the phase report covers what was implemented, files changed, architecture decisions, tests run with results, known limitations, and the next phase (CLAUDE.md). Gates G2a and G4a are mid-phase decision checkpoints: work continues on unaffected tasks while the owner reviews.

## 6. Working with coding agents

### 6.1 Task protocol (every backlog task)
1. **Read** the task's spec references (and CLAUDE.md). Check `STATUS_TRACKER.md` for dependencies.
2. **Plan** briefly: files to touch, tests to add. If the task is larger than "L", split it in the backlog first.
3. **Implement** within the owning module (BACKEND_ARCHITECTURE §2). No cross-module internals.
4. **Test**: unit/integration/component tests per TESTING_STRATEGY. Run `./mvnw verify` and/or `pnpm lint && pnpm typecheck && pnpm test`.
5. **Document**: update specs if behaviour changed, `STATUS_TRACKER.md` (task → Done), and README/`IMPLEMENTATION_STATUS.md` when user-visible.
6. **Commit & push** to `main` with a Conventional Commit message referencing task + requirement IDs (e.g. `feat(ingestion): safe zip extraction [P3-04] FR-003 FR-005`).

### 6.2 Guardrails for architectural consistency
| Guardrail | Mechanism |
|---|---|
| Module boundaries | Spring Modulith `verify()` + `@ApplicationModule(allowedDependencies)` (fails the build) |
| Forbidden APIs | ArchUnit: no `ProcessBuilder` outside parser fallback, no `javax.script`, no raw SQL concatenation helpers. ESLint: no `dangerouslySetInnerHTML` |
| API drift | OpenAPI snapshot diff + generated TS types in CI |
| Schema drift | Flyway validate. Schema snapshot reviewed. Never edit applied migrations |
| Design drift | Tokens only (no hard-coded colours). Contrast test. Component gallery screenshots |
| AI grounding | Citation/anchor validators with adversarial stub tests are mandatory for any AI feature |
| Scope creep | Tasks must reference an FR/NFR/AC in scope. New scope needs owner approval + MVP_SCOPE change log |
| Spec references | Every PR/commit references task IDs. Reviewers check spec sections listed in the task |

### 6.3 Git strategy
- **Trunk-based on `main`** (owner directive: all work committed and pushed to `main`). Small, frequent commits. Every push must leave `main` green.
- **Commit messages:** Conventional Commits (`feat`, `fix`, `test`, `docs`, `refactor`, `chore`, `perf`, `security`) with scope = module (`ingestion`, `frontend/code`, …) and `[task-id]`.
- **Tags:** per release (§4) plus `phase-N-done` at each approved gate.
- **CI:** GitHub Actions on every push (TESTING_STRATEGY §12). A red build is fixed before new feature work.
- **Optional short-lived branches** only for risky spikes (`spike/tree-sitter`), merged or discarded within the phase.
- **Never committed:** secrets, `.env`, data directory, `node_modules`, build output (`.gitignore` in place).

## 7. Effort estimate (indicative)
Ideal effort in focused agent/dev sessions. These are planning numbers, not commitments. They'll be re-estimated at each gate.

| Phase | Tasks (backlog) | Estimate |
|---|---|---|
| P0 | 6 | 1 day (mostly done) |
| P1 | 22 | 4–5 days |
| P2 | 16 | 3–4 days |
| P3 | 18 | 4 days |
| P4 | 34 | 9–11 days (Java 5–6, JS/TS 3–4, overview 1) |
| P5 | 14 | 4 days |
| P6 | 18 | 5 days |
| P7 | 11 | 3 days |
| P8 | 17 | 5 days |
| P9 | 11 | 3 days |
| P10 | 16 | 5 days |
| **Total** | **≈ 183** | **≈ 46–50 focused days** |

## 8. Top delivery risks

| Risk | Phase | Mitigation |
|---|---|---|
| Tree-sitter JNI on Java 21 doesn't work across platforms | P4d | Java-first ordering. Spike + gate G4a. TS-compiler fallback designed (REPOSITORY_PROCESSING §6.4) |
| qwen3:4b always-on thinking makes interactive features too slow | P2, P6 | Measured at G2a. Routing switch to gemma3/llama documented (MODEL_ROUTING §4) |
| Undocumented Ollama behaviours (disconnect, error format) | P2 | Verification tasks P2-12…P2-14 before features depend on them |
| Small-model output quality (paths, lessons, quizzes) | P5–P8 | Validation + repair + verification pipeline. Evaluation datasets per phase. Gates G5/G7/G8 |
| Scope creep from rich specs | All | Backlog limited to MVP. "S" items explicitly deferrable |
| Memory pressure on 16 GB | P2+ | Load policy + memory guard implemented in P2. Measured at each AI gate |
| Agent-induced architectural drift | All | Guardrails §6.2. Small tasks. Spec references |

## 9. What's deliberately not on this roadmap (MVP_SCOPE)
Coding exercises with execution, debugging labs, feature-flow tracing UI (data model is ready), private GitHub repos, project refresh in place, path editing, progress export, additional languages, multi-user, cloud LLM providers, desktop installer.
