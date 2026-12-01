# CodeMentor AI — MVP Scope & Phasing

Version 1.0 · 2026-11-29 · Companion to [PRD.md](PRD.md)

**Purpose:** draw a hard line around the MVP so the product ships something complete and reliable instead of many half-built features.

## 1. Scope rule

1. The MVP consists of exactly the **Must (M)** and **Should (S)** requirements in PRD §7.
2. **Must** items block MVP release. **Should** items are built if they fit the milestone, otherwise moved to the top of Phase 2. Any move is recorded in §6 of this document.
3. Anything else is **out of scope**, even if small. Adding scope requires: (a) owner approval, (b) a PRD update with new FR IDs, (c) an entry in the change log (§6).
4. **No placeholders:** an out-of-scope feature must not appear in the UI as a disabled button, "coming soon" teaser, or mock screen.

## 2. MVP: "Understand one project, locally"

**Outcome:** a student or developer can import a Java/JS/TS project, get an accurate map of it, explore and search the code with grounded AI explanations, follow a personalized learning path, test themselves with quizzes, and see their progress, all on their own laptop with Ollama.

| Module | In the MVP | Explicitly *not* in the MVP |
|---|---|---|
| 1 Project Import | ZIP upload, public GitHub URL (archive download), validation & limits, ignore rules, `.gitignore` (S), secret detection & masking, staged progress + cancel, project list/delete, duplicate warning | Private repos / GitHub tokens / OAuth, GitLab/Bitbucket, `git clone`, in-place refresh / re-sync, folder-path import from local disk, monorepo sub-project selection at import |
| 2 Project Intelligence | Language detection, technology detection with evidence, file roles, Java/JS/TS symbols, Spring/Express/Next.js constructs, import resolution, file + module dependency graphs, entry points, syntax-aware chunking, bge-m3 embeddings, keyword + hybrid search | Call graphs with type resolution, data-flow analysis, cross-language linking (e.g. frontend fetch → backend route), languages beyond Java/JS/TS, runtime/dynamic analysis |
| 3 Project Overview | Tech stack, structure, main modules, layer detection, interactive module graph, entry points, indexing status, AI narrative, complexity indicators (S) | Code-quality scoring, security vulnerability reports, architecture conformance rules, exportable architecture docs |
| 4 Learning Path | Onboarding inputs, concept catalogue + anchored concepts, modules → topics, objectives, difficulty, prerequisites, personalization, topic status, on-demand lessons, regenerate with archive | Path editing (C, FR-063), multiple concurrent paths, instructor-authored paths, spaced repetition scheduling, video/audio content |
| 5 Code Deep Dive | File tree, read-only Monaco viewer, outline, go-to-definition (S), explanation of file/symbol/range at 3 depths, structured sections, validated citations, streaming + stop, concept links (S), project tutor chat, limited-evidence handling, explanation cache (S) | Editing code, running code, debugger integration, feature/request flow tracing, diff/commit explanations, inline annotations saved by the user |
| 6 Practice Lab | Per-topic quizzes (MCQ, true/false, code-reading, explanation), validation, deterministic + rubric grading, feedback, dispute, attempts/retake, pending evaluation offline, weak-area practice (S) | **Coding exercises**, sandboxed code execution, debugging labs, timed exams, certificates |
| 7 Learning Progress | History, topic progress, assessment history, concept mastery, strengths/weak areas, rule-based recommendations, cross-project dashboard (S), reset (S) | Progress export / teacher reports, streaks and gamification, goals and reminders, learning analytics charts beyond basics |
| 8 Local AI Settings | Ollama URL + test, model list, per-task routing, embedding model change with re-index, health checks, global status, resource controls, loaded models (S), pull-command hints, privacy page, degraded mode, reset (S) | Automatic model download, cloud/external providers, model fine-tuning, GPU scheduling, benchmarking UI |
| Platform | Single local user, light/dark theme (S), Docker Compose for DB (and optionally the app), macOS primary | Accounts/login, multi-user, sync/backup to cloud, desktop installer (Electron/Tauri), mobile layout, i18n beyond English (pending Q2) |

## 3. Phase 2: "Practice & depth"

Prerequisite: MVP released and pilot findings reviewed. Ordered by expected value (to be re-prioritized with pilot data).

1. **Coding exercises**: modify or complete code from the project, verified by tests running in an isolated sandbox (container with no network, resource limits). Needs a dedicated security design.
2. **Feature / request flow tracing**: e.g. HTTP route → controller → service → repository → entity, using the dependency graph plus framework rules, visualized step by step.
3. **Project refresh**: re-sync a project to a newer version (ZIP or GitHub commit), migrating learning progress for unchanged anchors.
4. **Private GitHub repositories** via a fine-grained personal access token stored encrypted locally.
5. **Path editing** (FR-063) and custom topics.
6. **Python language support** (pending Q6).
7. **Progress export** (JSON/PDF report) (pending Q8).
8. Any **Should** items deferred from the MVP (see §6).
9. **8 GB machine profile**: tuned defaults and measured guidance for smaller laptops.

## 4. Phase 3: "Breadth & sharing"

- **Debugging labs**: injected bugs in a copy of the project for the learner to find, using the sandbox from Phase 2.
- **More languages**: C#, Go, Kotlin, PHP (via the `LanguageAnalyzer` interface).
- **Instructor mode**: share a curated learning path for a reference project with a class. Requires multi-user design.
- **Multi-user / accounts** for shared installations (e.g. a lab server).
- **Optional external LLM providers**: strictly opt-in, per-task, with a prominent "data leaves this machine" indicator (master instructions, Security).

## 5. Future possibilities (unprioritized, not committed)

IDE extension (VS Code/JetBrains) that opens CodeMentor at the current file · spaced-repetition review queue · voice tutor · team onboarding analytics · explaining Git history and pull-request diffs · architecture-decision extraction from history · gamification.

## 6. Scope change log

| Date | Change | Reason | Approved by |
|---|---|---|---|
| 2026-11-29 | Initial MVP scope defined | PRD v1.0 | Pending owner review |
| 2026-11-29 | **Proposed:** quiz hints (FR-102, S), lesson analogy + common-mistakes sections (FR-059 amendment), global learning navigation sections (FR-157) | Requested in the UI/UX design brief. Low cost, no new infrastructure | **Pending owner approval** |
| 2026-11-29 | Dark theme is the default (FR-156 wording) | UI/UX design brief | Owner (design brief) |
| 2026-11-29 | Quiz hints (FR-102) and lesson analogy/common-mistakes/summary sections (FR-059) **confirmed**. Short-answer and debugging question types added (FR-092: debugging = questions about deterministic, labelled code modifications, not Phase 3 debugging labs). Deep-explanation and quiz-verification routing tasks added (FR-133). Blind quiz verification (FR-094). Per-criterion grading with confidence (FR-096) | Owner's AI engine brief | Owner (AI brief) |
| 2026-11-29 | FR-157 (global learning navigation) | Still pending | **Pending owner approval** |
| 2026-12-01 | FR-157 (global learning navigation) **declined**. Learning stays in each project's tabs (Learn, Practice, Progress), and the Dashboard brings projects together | Owner decision at gate G9 | Owner (G9) |

## 7. Guardrails against feature expansion

- **Milestone gating:** each roadmap milestone needs owner approval before the next starts (`CLAUDE.md`).
- **"Does it serve the core journey?" test:** a proposed MVP addition must directly improve one step of the core journey (PRD §5 story map), or fix a risk in PRD §11. Otherwise it goes to Phase 2+.
- **Prefer depth over breadth:** improving grounding, reliability, or UX of an existing MVP feature beats adding a new one.
- **Deterministic first:** if a fact can be extracted programmatically, don't add an LLM step for it.
