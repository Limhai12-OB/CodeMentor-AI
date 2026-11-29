# CodeMentor AI — Product Specification (MVP)

> "Don't just build with AI. Understand what you build."

Status: draft v1 (Milestone 0), 2026-11-29. Changes go through the project owner.

## 1. Problem

Students and junior developers increasingly produce working software with AI coding agents but can't explain how it works: why the project is structured as it is, how a request flows through it, or what a framework is doing for them. Generic tutorials don't use *their* code, and general-purpose chatbots invent file names and APIs that don't exist in the project.

## 2. Target users

| Persona | Context | Primary need |
|---|---|---|
| **IT student** | Has a course or capstone project, often AI-assisted. Knows basic syntax. | Understand and defend their own project; learn the frameworks it uses. |
| **Junior developer** | Joined a team or inherited a codebase. | Get oriented quickly: structure, entry points, main flows. |
| **Self-learner** | Builds side projects with AI agents. | Turn generated code into real understanding; find gaps in their knowledge. |

Assumptions: one user per installation (local, single-user). Laptop hardware (reference machine: Apple Silicon, 10 cores, 16 GB RAM). Offline-capable once models are pulled.

## 3. Product principles

1. **Facts from code, teaching from AI.** Structure, symbols, dependencies, and technologies are extracted deterministically. The LLM explains, teaches, and assesses; it does not decide what exists.
2. **Every claim cites the source.** Explanations and lessons link to real files and line ranges. References that can't be resolved in the index are removed before display.
3. **Local by default.** No data leaves the machine. Any future external call is opt-in and labelled in the UI.
4. **Honest about uncertainty.** When retrieval finds nothing relevant, the tutor says so instead of guessing.
5. **Respect the laptop.** Bounded memory, one active LLM at a time, visible progress for long jobs, cancellable work.

## 4. Core user journey

1. **Set up AI** → Settings shows Ollama status, the installed models, and the model assigned to each task. A health check confirms readiness.
2. **Import** → Upload a ZIP or paste a public GitHub URL. The import is validated, extracted into a sandboxed project folder, and scanned for secrets.
3. **Analyze & index** → A background job (with visible progress) detects languages and frameworks, parses source files, extracts symbols and imports, builds the dependency graph, chunks code, and embeds the chunks.
4. **Orient** → The Project Overview shows the tech stack, structure, entry points, key components, and a module dependency graph.
5. **Explore** → File Explorer + Monaco viewer. Select a file, symbol, or code range → **Deep Dive** gives a grounded explanation with citations, related code, and the concepts involved.
6. **Search** → Natural-language or keyword search over the project ("where are users authenticated?") returns ranked code locations.
7. **Learn** → Generate a personalized **Learning Path** (based on the project and the user's self-assessed level): modules → topics → lessons built from the project's own code.
8. **Test** → Each topic has a quiz (multiple choice + short answer). Multiple choice is graded deterministically; short answers are graded by the LLM against a rubric and source evidence, with feedback.
9. **Track** → The Progress view shows completed topics, quiz scores, and weak concepts to revisit.

## 5. Functional requirements

IDs are referenced from the roadmap and tests.

### 5.1 AI configuration (MVP items 15–17)
- **FR-AI-1** Configure the Ollama base URL (default `http://localhost:11434`). Persisted.
- **FR-AI-2** List installed models from Ollama (`/api/tags`), with size and family.
- **FR-AI-3** Assign a model per task type: `TUTOR_CHAT`, `EXPLANATION`, `LESSON_GENERATION`, `QUIZ_GENERATION`, `ANSWER_EVALUATION`, `QUICK_TASK`, `EMBEDDING`. Defaults: qwen3:4b (chat, explanation, lessons), qwen2.5:7b (evaluation), qwen3:4b (quiz generation), llama3.2:3b (quick), bge-m3 (embedding). Reject assigning a model that isn't installed.
- **FR-AI-4** Health check: Ollama reachable, each assigned model present, and a one-shot generation/embedding probe with its latency. Shown in Settings and as a global status indicator.
- **FR-AI-5** Clear degraded mode: if Ollama is down, non-AI features (import, explorer, analysis, keyword search) keep working and AI actions show an actionable message.

### 5.2 Project import (MVP items 1–2)
- **FR-IMP-1** ZIP upload with limits: compressed size ≤ 200 MB, uncompressed ≤ 1 GB, ≤ 50 000 entries, per-entry compression ratio ≤ 100. All configurable.
- **FR-IMP-2** Reject path traversal (`..`, absolute paths, drive letters) and skip symlinks and device entries. Extraction happens only inside the project's own directory.
- **FR-IMP-3** Public GitHub import from `https://github.com/{owner}/{repo}[/tree/{ref}]`. The repository archive is downloaded through the GitHub API's zipball endpoint and goes through the same ZIP pipeline. No `git clone`, so no hooks, submodules, or LFS. Strict URL validation (host allow-list, owner/repo pattern). Private repositories are out of scope for the MVP.
- **FR-IMP-4** Ignore rules: `.git/`, `node_modules/`, `target/`, `build/`, `dist/`, `.next/`, vendored or minified files, binaries (detected by content), files > 1 MB. `.gitignore` is respected for indexing.
- **FR-IMP-5** Secret detection: sensitive filenames (`.env*`, `*.pem`, `*.key`, `id_rsa*`, `*.p12`, `*.keystore`, `credentials*.json`, …) and content patterns (private key headers, AWS/GitHub/Slack/Google token formats, high-entropy values assigned to `password`/`secret`/`token` keys). Flagged files are **never** chunked, embedded, or sent to an LLM. They appear in the explorer with a "sensitive — content hidden" badge, and matched values are masked if viewed.
- **FR-IMP-6** Projects list: name, source, languages, size, status, last opened. Delete a project only after explicit confirmation; deletion removes files, index, and learning data.

### 5.3 Repository analysis (MVP items 3, 7)
- **FR-AN-1** Language detection per file (extension + shebang + content heuristics) and project-level statistics.
- **FR-AN-2** Technology/framework detection from manifests: `pom.xml`, `build.gradle(.kts)`, `package.json`, lockfiles, `tsconfig.json`, `next.config.*`, `application.properties/yml`, `Dockerfile`, `docker-compose.yml`. Each detection records its evidence (file + line).
- **FR-AN-3** Symbol extraction for Java, JavaScript, TypeScript: packages/modules, classes, interfaces, enums, records, functions, methods, fields, exports, React components, plus Spring annotations (`@RestController`, `@Service`, `@Entity`, `@RequestMapping` routes) and Next.js/Express routes where recognisable. Each symbol has a file and line range.
- **FR-AN-4** Dependency analysis: file-level imports resolved to project files where possible (Java packages, relative/aliased TS/JS imports via tsconfig `paths`), external dependencies from manifests, and an aggregated module graph.
- **FR-AN-5** Entry point detection: `main` methods, `@SpringBootApplication`, `package.json` `main`/`scripts` (read only, never executed), Next.js `app/`/`pages/` routes, server bootstrap files.
- **FR-AN-6** Project Overview page: summary, tech stack with evidence, directory structure, entry points, key components (ranked by centrality and size), a dependency graph (React Flow), and a short AI-written narrative grounded in these facts.

### 5.4 File explorer (MVP item 4)
- **FR-FE-1** Lazy-loaded tree with file icons, language badges, sensitive/ignored markers, and filtering.
- **FR-FE-2** Read-only Monaco viewer with syntax highlighting, a symbol outline, go to definition within the project (from the index), and line selection that launches a Deep Dive.

### 5.5 Indexing & semantic search (MVP items 5–6)
- **FR-IX-1** Syntax-aware chunking: by symbol (class/method/function), with a sliding-window fallback for other files. Chunks carry the file path, line range, language, and symbol.
- **FR-IX-2** Embeddings via bge-m3 (1024 dimensions), stored in pgvector with an HNSW index. Batched, resumable, cancellable, with progress reporting.
- **FR-IX-3** Hybrid search: PostgreSQL full-text search (identifier-aware tokenisation) plus vector similarity, fused with reciprocal rank fusion. Filters by language, path, and symbol kind.
- **FR-IX-4** Re-indexing a project replaces its index atomically. The previous index stays usable until the new one completes.

### 5.6 Code Deep Dive & grounded explanations (MVP items 10–11)
- **FR-DD-1** Explain a file, a symbol, or a selected range. Context = the target code + retrieved related chunks + deterministic facts (callers/callees/imports from the index).
- **FR-DD-2** Response sections: purpose, how it works step by step, key concepts (linked to learning topics), connections to the rest of the project, and things to watch out for.
- **FR-DD-3** Citations: the model is instructed to cite `[path:start-end]`. Every citation is validated against the index. Invalid ones are removed and logged, and the UI renders valid ones as links into the viewer.
- **FR-DD-4** Tutor chat scoped to a project: follow-up questions with retrieval, streamed responses, and a visible "sources used" list. Answers "I couldn't find this in the project" when retrieval confidence is low.
- **FR-DD-5** Explanation depth control: beginner / intermediate / advanced.

### 5.7 Learning paths, modules, topics (MVP items 8–9)
- **FR-LP-1** Inputs: project analysis facts, detected technologies, the user's self-rated familiarity with each technology (quick onboarding form), and an optional goal ("prepare for my capstone defence", "understand the backend").
- **FR-LP-2** Output: path → ordered modules → topics. Each topic has learning objectives, prerequisite topics, related concepts, and **anchors** (files/symbols in the project that demonstrate it). Generated as schema-constrained JSON. Anchors are validated against the index; topics with no valid anchor are either re-generated or marked "general concept".
- **FR-LP-3** Lesson content per topic is generated on demand and cached: concept explanation → walk-through of the project's own code (with citations) → summary → check-your-understanding questions.
- **FR-LP-4** The user can regenerate a lesson, mark it as understood, or ask the tutor about it.

### 5.8 Quizzes & evaluation (MVP items 12–13)
- **FR-QZ-1** Per-topic quiz (default 5 questions): multiple choice, true/false, code-reading ("what does this method return when…"), and short answer. Every question references source anchors.
- **FR-QZ-2** Generated questions are validated: schema, exactly one correct option, anchors resolvable, no duplicate questions.
- **FR-QZ-3** Multiple choice and true/false are graded deterministically. Short answers are graded by the evaluation model against a generated rubric and the anchored source, producing a score (0–1), feedback, and the misconception identified.
- **FR-QZ-4** Attempts are stored, and the user can retake a quiz with newly generated questions.

### 5.9 Progress tracking (MVP item 14)
- **FR-PR-1** Per project: topic status (not started / in progress / completed), lesson views, quiz attempts and best scores, and time of last activity.
- **FR-PR-2** Concept mastery estimate from quiz results. "Review next" suggestions for weak concepts.
- **FR-PR-3** Dashboard: overall completion, per-module progress, recent activity.

### 5.10 UI (MVP item 18)
- **FR-UI-1** Developer-oriented, dark/light theme, usable at 1280×720 and up. Collapsible panels for smaller widths. Mobile is readable but not a design target.
- **FR-UI-2** Every data view has loading, empty, and error states. Long jobs show stage, percentage, and a cancel button.
- **FR-UI-3** Keyboard navigation for main actions. Accessible contrast (WCAG AA).

## 6. Non-functional requirements

| ID | Requirement |
|---|---|
| NFR-1 | Analysis (no embeddings) of a 2 000-file project in < 60 s on the reference machine. |
| NFR-2 | Embedding throughput reported live. Indexing can run in the background while the user explores. |
| NFR-3 | App footprint (JVM + Postgres + Next.js) < 2.5 GB RAM, excluding Ollama. Only one generation model kept warm by default (configurable `keep_alive`). |
| NFR-4 | Time to first streamed token for a tutor answer < 5 s on the reference machine with qwen3:4b warm. |
| NFR-5 | No network calls except to the configured Ollama URL and, for GitHub import only, `api.github.com`/`codeload.github.com`. |
| NFR-6 | Backend binds to `127.0.0.1` by default. CORS is allowed only for the frontend origin. |
| NFR-7 | Data survives restarts. Schema changes go through Flyway migrations, and existing data is never dropped. |

## 7. Out of scope for the MVP (future extensions)

Feature/request flow tracing across layers, debugging labs, coding exercises with execution sandboxes, advanced analytics, private GitHub repositories / OAuth, multi-user accounts, languages beyond Java/JS/TS, cloud LLM providers, collaborative features.

The architecture keeps room for these: a language analyzer SPI, an LLM provider interface, and a user ID column reserved in learning/progress tables.

## 8. Open questions for the owner

1. Single local user with no login for the MVP: OK? (Assumed yes.)
2. UI language: English only for the MVP? (Assumed yes.)
3. Maximum project size we must support well. (Assumed ~5 000 source files.)
