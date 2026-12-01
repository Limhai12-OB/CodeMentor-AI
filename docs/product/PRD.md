# CodeMentor AI — Product Requirements Document

| | |
|---|---|
| **Version** | 1.0 (draft for owner review) |
| **Date** | 2026-11-29 |
| **Status** | Pre-implementation. Supersedes `docs/PRODUCT_SPEC.md` (M0 draft) |
| **Companion docs** | [USER_PERSONAS.md](USER_PERSONAS.md) · [USER_STORIES.md](USER_STORIES.md) · [MVP_SCOPE.md](MVP_SCOPE.md) · [../architecture/](../architecture/SYSTEM_ARCHITECTURE.md) · [../ROADMAP.md](../ROADMAP.md) |

> **Don't just build with AI. Understand what you build.**

**How to read this document.** The PRD defines *what* the product does and *how we know it works*. The documents in `docs/architecture/` define *how* it is built. Requirement IDs (`FR-xxx`, `NFR-xxx`, `AC-xxx`, `US-xxx`, `RISK-xx`) are stable: tests, roadmap items, and commits reference them. IDs are never reused, and gaps between ranges are deliberate so requirements can be added inside a module.

**Evidence convention.** This document uses no market statistics or user research, because none has been run for this product. Statements are labelled as follows:
- **[Fact]**: verifiable without product-specific research (e.g. how Ollama or ZIP files work).
- **[Hypothesis]**: a belief the product is betting on. Each is listed in §2.4 with how the MVP will test it.
- **[Decision]**: a product choice made in this document. Decisions are revisited only through the owner.

---

## 1. Product Overview

CodeMentor AI is a **local-first, AI-powered learning platform** that turns a user's own software project into an interactive course.

The user imports a repository (ZIP or public GitHub URL). CodeMentor AI:
1. **Analyzes it deterministically**: languages, frameworks, file structure, symbols (classes, methods, functions), imports, dependencies, and entry points are extracted by parsers, not guessed by an LLM.
2. **Indexes it** for keyword and semantic search.
3. **Teaches from it** using local LLMs (Ollama): source-grounded explanations, a personalized learning path of modules and topics, lessons built from the project's own code, quizzes, and answer evaluation.
4. **Tracks learning**: topic progress, assessment history, strengths, weak areas, and recommendations.

All processing happens on the user's machine. No account, API key, or cloud service is required. **[Decision]**

**Primary audiences:** IT/CS students, junior developers, developers onboarding to unfamiliar projects, and developers using AI coding agents who want to understand rather than blindly accept generated code.

**Initial language support:** Java, JavaScript, TypeScript. **[Decision]**

---

## 2. Problem Statement

### 2.1 Problem areas

| # | Problem area | Status | Detail |
|---|---|---|---|
| P1 | AI-generated software is becoming common | **[Fact]** AI coding assistants and agents are widely available, including inside mainstream editors, and can produce whole features or projects from natural-language prompts. | The amount of code a person can *produce* is no longer bounded by what they *understand*. |
| P2 | Developers use code they don't fully understand | **[Hypothesis H1]** | When code arrives faster than it can be read, developers (especially learners) accept code that compiles and appears to work. They then cannot explain, debug, extend, or defend it, e.g. in a project defence, code review, or interview. |
| P3 | Generic courses don't explain the user's project | **[Fact]** Courses and tutorials teach predefined examples. They have no access to a learner's repository. | The learner must transfer concepts from a toy example to their own code. That transfer step is where many learners get stuck **[Hypothesis H2]**. |
| P4 | Repository documentation is incomplete | **[Hypothesis H3]** Student and AI-generated projects often lack architecture docs, and READMEs, where present, describe setup rather than design. | A newcomer has no map of the project. |
| P5 | Execution flows are hard to follow | **[Fact]** In layered frameworks (e.g. Spring Boot, Next.js), control flow passes through framework conventions (annotations, file-based routing, dependency injection) that aren't visible as explicit calls. | Beginners can't see *why* a method runs or *how* a request reaches it. |
| P6 | Students lack ways to practice concepts from their own projects | **[Hypothesis H4]** | Exercises exist for generic concepts, not for "the JPA entity you wrote yesterday". Practice is disconnected from the learner's work. |
| P7 | AI chat tools don't provide structured, adaptive, project-based learning | **[Fact]** General chat assistants respond to individual questions. Without a repository index they don't know the project, and they don't maintain a curriculum or track mastery. **[Fact]** LLMs can produce plausible but non-existent file names, APIs, and explanations ("hallucinations"). | The learner must know what to ask, can't verify answers against the code easily, and gets no sense of progress. |
| P8 | Learning platforms teach predefined curricula | **[Fact]** Mainstream learning platforms are structured around fixed courses. | There's a gap between *the curriculum* and *the codebase in front of the learner*. |

### 2.2 Consequences (if unaddressed)
- Learners graduate or ship with **shallow understanding** of their own work (H1). They struggle to debug, maintain, or explain it.
- **Over-reliance on AI**: when generated code breaks, the developer asks the AI again instead of reasoning about it, which compounds the gap.
- **Slow onboarding** for junior developers joining existing codebases (P4, P5).
- **Erosion of trust**: hallucinated explanations from general chatbots teach incorrect facts about the learner's own code (P7).

### 2.3 Why a project-based tutor can address this
A tutor that has *the actual repository* as its curriculum can:
1. **Remove the transfer step (P3, P8)**: every concept is taught through the learner's own files and symbols.
2. **Provide a map (P4, P5)**: deterministic analysis produces structure, entry points, and dependency graphs even when no documentation exists.
3. **Be verifiable (P7)**: every explanation cites real file paths and line ranges, which the system checks before showing them.
4. **Structure and adapt (P6, P7)**: a generated learning path, quizzes on the learner's own code, and mastery tracking turn ad-hoc questions into a progression.
5. **Respect privacy and cost**: local models mean students can use it on course or employer code without sending it to a third party and without paid API keys.

### 2.4 Product hypotheses to validate in the MVP

| ID | Hypothesis | MVP validation method |
|---|---|---|
| H1 | Developers using AI tools frequently can't explain parts of their own projects. | Pre-test in pilot sessions: comprehension questions about the participant's own project. |
| H2 | Learning concepts through one's own code improves comprehension more than generic explanations. | Pilot pre/post comprehension test. Qualitative interviews. (A controlled comparison is out of MVP scope.) |
| H3 | Target projects often lack design documentation. | Inspect pilot participants' repositories (with consent): presence of architecture docs. |
| H4 | Learners will practice more when exercises use their own code. | Engagement metrics (G2) in the pilot. |
| H5 | 3–7B local models, combined with deterministic analysis and validation, produce explanations good enough to teach from. | Model evaluation (`docs/MODEL_EVALUATION.md`) + human quality ratings (G3, G5). |
| H6 | Users will accept local-model latency in exchange for privacy and zero cost. | Pilot satisfaction (G7) and drop-off during AI operations. |

**Pilot study [Decision]:** before declaring the MVP successful, run moderated sessions with **5–8 participants** across the three personas, using their own (or a provided) project. The product has **no telemetry** (NFR-030). Metrics come from the local database of consenting pilot participants, plus questionnaires.

---

## 3. Product Goals & Success Criteria

All numeric targets are **initial hypotheses** to be re-baselined after the pilot. They are not commitments derived from data.

| Goal | Metric | MVP target | Measurement |
|---|---|---|---|
| **G1 Project understanding** | Score on a 10-question comprehension test about the participant's project (structure, flows, responsibilities), before vs after a 60-minute session | ≥ 30% relative improvement (median) | Pilot pre/post test |
| | Self-rated confidence explaining the project (1–5) | +1.0 median increase | Pilot questionnaire |
| **G2 Learning engagement** | Pilot participants who complete ≥ 3 topics within 7 days | ≥ 60% | Local DB (`topic_progress`) |
| | Participants who return for a second session on a different day | ≥ 50% | Local DB (activity timestamps) |
| **G3 Code comprehension** | Accuracy on code-reading questions for a concept: first attempt vs later attempt | Positive improvement for ≥ 70% of participants who retake | Local DB (`quiz_answer`) |
| | Displayed citations that resolve to real files and lines | **100% (system invariant)** | Automated validator + tests |
| | Human rating of explanation correctness (1–5) on a fixed evaluation set | ≥ 4.0 mean | Model evaluation |
| **G4 Personalized learning** | Generated topics with ≥ 1 valid source anchor | ≥ 90% | Automated (generation logs) |
| | Participant rating of path relevance to their project and level (1–5) | ≥ 4.0 mean | Pilot questionnaire |
| **G5 Learning assessment** | Agreement of LLM short-answer grades with a human grader (exact or ±1 step on the 3-step scale) | ≥ 80% on a labelled set of 50 answers | Evaluation set |
| | Re-grade consistency (same answer graded 3×, identical score) | ≥ 90% | Automated evaluation |
| | Generated questions passing validation without manual fixes | ≥ 85% | Generation logs |
| **G6 Local AI adoption** | MVP features requiring a cloud service or API key | 0 | Review + NFR-031 network test |
| | Time from launch (models already pulled) to green health check | ≤ 10 minutes, following the README | Pilot observation |
| | Core journey runs on the reference machine (16 GB RAM, Apple Silicon) | Yes, without swapping-induced failures | M10 performance check |
| **G7 User experience** | System Usability Scale | ≥ 70 | Pilot questionnaire |
| | Core-task success without help (import, find a feature's code, get an explanation, finish a quiz) | ≥ 90% | Pilot observation |
| | Time from import to usable Project Overview (medium project, ~1 000 source files, excl. embeddings) | ≤ 2 minutes | NFR-001 measurement |

**MVP is "successful" when:** all MVP acceptance criteria (§10) pass, the system invariants (100% citation validity, 0 cloud dependencies) hold, and ≥ 5 of the 7 goal areas meet their targets in the pilot. Any goal that misses produces a documented decision: fix, re-baseline, or accept.

---

## 4. Target Users (summary)

Full personas: [USER_PERSONAS.md](USER_PERSONAS.md).

| Persona | One-line | Key need |
|---|---|---|
| **A: IT Student ("Dara")** | Final-year student, builds course/capstone projects with AI help | Understand and *defend* their own project; learn the concepts underneath |
| **B: Junior Developer ("Sokha")** | First job, joins an unfamiliar codebase or framework | Get oriented fast; learn the framework through the real code |
| **C: AI-Assisted Developer ("Vannak")** | Experienced, uses coding agents heavily | Verify and understand generated code before trusting it |

Persona names are illustrative placeholders, not real people.

---

## 5. User Stories (summary)

Full catalogue with priorities and requirement links: [USER_STORIES.md](USER_STORIES.md). There are 61 stories across 12 epics: Import, Analysis, Explorer, Overview, Learning Path, Lessons, Code Explanations, Quizzes, Answer Evaluation, Progress, Search, Model Configuration.

---

## 6. Product Modules

Eight user-facing modules, each mapped to backend modules in `architecture/BACKEND_ARCHITECTURE.md` §2.

| # | Module | Purpose | Backend module(s) | Requirements |
|---|---|---|---|---|
| 1 | Project Import | Get a project in safely | `project`, `storage`, `jobs` | FR-001–FR-020 |
| 2 | Project Intelligence | Deterministic facts + index + retrieval | `analysis`, `indexing`, `search` | FR-021–FR-040 |
| 3 | Project Overview | The map of the project | `analysis`, `tutor` (narrative) | FR-041–FR-050 |
| 4 | Learning Path | Personalized curriculum from the project | `learning` | FR-051–FR-070 |
| 5 | Code Deep Dive | Explore and understand code with grounded explanations | `project`, `tutor`, `search` | FR-071–FR-090 |
| 6 | Practice Lab | Quizzes, evaluation, feedback | `assessment` | FR-091–FR-110 |
| 7 | Learning Progress | History, mastery, recommendations | `progress` | FR-111–FR-130 |
| 8 | Local AI Settings | Ollama, models, routing, health, privacy | `ai`, `settings` | FR-131–FR-150 |
| — | Cross-cutting | Jobs, errors, confirmations, navigation | `jobs`, `common` | FR-151–FR-160 |

### Module 1: Project Import
**Purpose:** let a user bring a project in through ZIP upload or a public GitHub URL, safely and with clear feedback, treating all content as untrusted.
- **ZIP import:** drag-and-drop or file picker. Streamed upload. Validated before and during extraction.
- **GitHub import:** public repositories only in the MVP, downloaded as an archive via the GitHub API. **Never `git clone`**, so no hooks, submodules, or LFS execution.
- **Validation:** format, size, entry count, compression ratio, path safety.
- **File filtering:** default ignore list, `.gitignore`, binary and oversized file handling, secret detection.
- **Metadata:** name, source, ref/commit, size, counts, languages, timestamps.
- **Import status:** a staged pipeline with progress, cancel, and clear terminal states.
- **Error handling:** human-readable reasons, suggested fixes, full cleanup of partial data.

### Module 2: Project Intelligence
**Purpose:** extract facts from the code deterministically, and build the search index that every AI feature relies on.
- Language detection, framework/technology detection with evidence, file structure classification.
- Symbol extraction: classes, interfaces, enums, records, methods, functions, fields, exports, React components, framework routes.
- Imports and basic dependency analysis (file graph, module graph, external dependencies).
- Code indexing (syntax-aware chunks + embeddings) and retrieval (keyword, semantic, hybrid).

### Module 3: Project Overview
**Purpose:** answer "what is this project and how is it organized?" within minutes of import.
- Technologies with evidence, project structure, main modules, architecture overview (detected layers + dependency graph), complexity indicators, entry points, indexing status, and an AI narrative built only from the deterministic facts.

### Module 4: Learning Path
**Purpose:** turn the project into a personalized, ordered curriculum.
- Concept extraction (deterministic concept catalog + validated LLM suggestions), topic organization into modules, prerequisites, difficulty levels, learning objectives, topic status, and lessons generated on demand.

### Module 5: Code Deep Dive
**Purpose:** let the user understand any file, class, method, or selection, with evidence.
- File explorer, read-only code viewer, symbol selection, go-to-definition, explanations (purpose / why it exists, step-by-step walkthrough, concepts, related files, pitfalls), validated source evidence, follow-up tutor chat.

### Module 6: Practice Lab
**Purpose:** check and reinforce understanding with questions grounded in the project.
- Concept quizzes: multiple choice, true/false, code reading, explanation-based. Deterministic and rubric-based evaluation, per-question feedback, topic-specific and weak-area practice. **Coding exercises are Phase 2.**

### Module 7: Learning Progress
**Purpose:** show the learner where they stand and what to do next.
- Learning history, topic progress, assessment history, strengths, weak areas, explainable recommendations.

### Module 8: Local AI Settings
**Purpose:** make local AI configurable, observable, and resource-conscious.
- Ollama connection, model list, per-task routing, embedding model configuration, health checks, loaded-model and resource controls, and a local-first data policy page.

---

## 7. Functional Requirements

Priority: **M** = Must (MVP), **S** = Should (MVP if time allows, otherwise first in Phase 2), **C** = Could (Phase 2+). Only M and S are in the MVP. See [MVP_SCOPE.md](MVP_SCOPE.md).

### 7.1 Module 1: Project Import

| ID | Requirement | Pri |
|---|---|---|
| FR-001 | The system shall accept a project as a `.zip` upload through drag-and-drop or a file picker. It shall verify the ZIP signature (magic bytes), not just the file extension. | M |
| FR-002 | The system shall enforce configurable limits with defaults: compressed upload ≤ 200 MB, total uncompressed ≤ 1 GB, ≤ 50 000 entries. Limits are checked while streaming, not by trusting ZIP headers. | M |
| FR-003 | The system shall reject any archive containing an entry whose normalised path is absolute, contains a drive letter, or resolves outside the project root (zip-slip). The whole import fails. Nothing is partially extracted. | M |
| FR-004 | The system shall skip symbolic links, hard links, and device or special entries during extraction, and record each skipped entry in the import report. | M |
| FR-005 | The system shall abort extraction when an entry's compression ratio exceeds a configurable limit (default 100:1) or when the running uncompressed total exceeds the limit (zip-bomb protection). | M |
| FR-006 | The system shall not extract nested archives (`.zip`, `.jar`, `.tar.gz`, …). They are stored as binary files and excluded from analysis. | M |
| FR-007 | The system shall accept a GitHub URL of the form `https://github.com/{owner}/{repo}` optionally followed by `/tree/{ref}`. Any other host, scheme, or pattern is rejected with a validation message before any network call. | M |
| FR-008 | The system shall download GitHub repositories only as archives through `api.github.com`. It follows redirects only to `codeload.github.com`, applies the FR-002 limits while streaming, and passes the archive through the same pipeline as FR-001–FR-006. The resolved commit SHA is recorded. | M |
| FR-009 | The system shall map GitHub failures to specific messages: not found / private (404), rate limited (403/429, including reset time if provided), too large, network unavailable. | M |
| FR-010 | The system shall exclude by default, from analysis and indexing: `.git/`, `node_modules/`, `target/`, `build/`, `dist/`, `out/`, `.next/`, `coverage/`, `.gradle/`, `.idea/`, `.vscode/`, minified files (`*.min.js`), source maps, and lockfiles' contents (lockfiles are still read for technology detection). Excluded files remain visible in the explorer, marked "ignored". | M |
| FR-011 | The system shall respect the project's root `.gitignore` for indexing, and show ignored files as "ignored" in the explorer. | S |
| FR-012 | The system shall detect binary files by content inspection and exclude them, and any text file > 1 MB (configurable), from parsing and indexing. Such files remain listed with a reason. | M |
| FR-013 | The system shall flag files as sensitive by filename pattern, including at least: `.env`, `.env.*`, `*.pem`, `*.key`, `*.p12`, `*.pfx`, `*.jks`, `*.keystore`, `id_rsa*`, `id_ed25519*`, `credentials*.json`, `*.tfstate`, `.npmrc`, `.pypirc`. | M |
| FR-014 | The system shall scan text content for secrets: private-key headers, AWS access key IDs, GitHub tokens, Slack tokens, Google API keys, JWTs, and high-entropy values assigned to keys named like `password`, `secret`, `token`, `api_key`. Files with matches are flagged sensitive, *or* the matched values are masked in all derived data (chunks, explanations, viewer). Masking is used for individual values in otherwise normal source files. | M |
| FR-015 | Sensitive files shall never be chunked, embedded, included in LLM context, or shown in full. The viewer shows "Sensitive: content hidden" with the reason. | M |
| FR-016 | The system shall store project metadata: display name (editable, defaults to archive/repo name), source type (ZIP/GitHub), GitHub URL + ref + commit SHA, import timestamp, total size, file counts (total/source/ignored/sensitive/binary), and language breakdown. | M |
| FR-017 | Import shall run as a background job with states `QUEUED → EXTRACTING → SCANNING → ANALYZING → INDEXING → READY`, plus terminal states `FAILED` and `CANCELLED`. The UI shows the current stage, percentage where measurable, elapsed time, and a cancel action. | M |
| FR-018 | On failure or cancellation, the system shall remove all partially extracted files and partial database records, and show a human-readable reason with a suggested fix (e.g. "Archive exceeds 1 GB uncompressed. Remove build output and retry."). | M |
| FR-019 | The system shall list all projects with name, source, primary languages, status, size, and last opened time. Deleting a project requires explicit confirmation naming the project, and removes its files, index, learning data, and progress. | M |
| FR-020 | Re-importing an existing source shall create a **new** project and never overwrite an existing one. The system shall warn when an identical archive hash or GitHub commit SHA was already imported. | M |

### 7.2 Module 2: Project Intelligence

| ID | Requirement | Pri |
|---|---|---|
| FR-021 | The system shall detect each file's language from extension, shebang, and, for ambiguous extensions, content heuristics. MVP parsed languages: Java, JavaScript (`.js`, `.mjs`, `.cjs`, `.jsx`), TypeScript (`.ts`, `.tsx`). Other text files are classified (Markdown, JSON, YAML, XML, properties, SQL, HTML, CSS, shell, Dockerfile) but not symbol-parsed. | M |
| FR-022 | The system shall compute project statistics: files and lines of code per language, and source/test/config/docs file counts. | M |
| FR-023 | The system shall detect technologies from manifests and configuration (`pom.xml`, `build.gradle(.kts)`, `package.json`, `tsconfig.json`, `next.config.*`, `vite.config.*`, `application.properties/yml`, `Dockerfile`, `docker-compose.yml`). MVP catalogue at minimum: Java, Maven, Gradle, Spring Boot, Spring Web MVC, Spring Data JPA, Spring Security, Hibernate/JPA, Lombok, JUnit, Mockito, Node.js, npm/pnpm/yarn, TypeScript, React, Next.js, Express, NestJS, Vite, Tailwind CSS, Jest, Vitest, Docker. Each detection records version (if declared) and evidence (file + line). | M |
| FR-024 | The system shall classify each file's role as source, test, configuration, build, documentation, asset, or other, using path conventions (`src/main`, `src/test`, `__tests__`, `*.test.ts`, …). | M |
| FR-025 | The system shall extract Java symbols: package, imports, classes, interfaces, enums, records, annotations types, methods (with parameters and return type), constructors, and fields. It shall record modifiers, annotations, Javadoc, parent symbol, and start/end lines. | M |
| FR-026 | The system shall extract JS/TS symbols: functions (declarations, arrow functions assigned to identifiers), classes, methods, interfaces, type aliases, enums, exported members, and React components (functions returning JSX, capitalised). It records start/end lines and export status. | M |
| FR-027 | The system shall recognise framework constructs: Spring stereotypes (`@RestController`, `@Controller`, `@Service`, `@Repository`, `@Component`, `@Configuration`, `@Entity`), HTTP route mappings (`@GetMapping` etc. with resolved paths), Express routes (`app.get/router.post(...)` with literal paths), and Next.js App/Pages Router routes from file paths. | M |
| FR-028 | The system shall extract imports per file and resolve them to project files where possible: Java by fully qualified name, JS/TS by relative path, index files, and `tsconfig` `baseUrl`/`paths`. Unresolved imports are recorded as external (package name) or unresolved. | M |
| FR-029 | The system shall list external dependencies from manifests with declared version and scope (e.g. compile/test, dependencies/devDependencies). | M |
| FR-030 | The system shall build a file-level dependency graph and an aggregated module-level graph (by Java package or top-level source directory), including fan-in and fan-out per node. | M |
| FR-031 | The system shall detect entry points: Java `main` methods, `@SpringBootApplication` classes, `package.json` `main`/`bin`/`scripts` (read as data, never executed), Next.js route files, and server bootstrap files (e.g. files calling `app.listen`). | M |
| FR-032 | A parse failure in one file shall not fail the job. The file is recorded with a diagnostic and falls back to line-based chunking. The count of files with diagnostics is visible in indexing status. | M |
| FR-033 | The system shall chunk indexable files syntax-aware: one chunk per method/function/small class where possible, statement-boundary splitting with overlap for large symbols, heading/window chunks for non-code files. Target ≤ 400 tokens. Each chunk carries file path, line range, language, and enclosing symbol. | M |
| FR-034 | The system shall embed chunks with the configured embedding model (default `bge-m3`). Embedding is batched, resumable after restart, cancellable, and reports progress (chunks done / total, throughput). | M |
| FR-035 | Keyword search (PostgreSQL full-text, identifier-aware: `getUserById` matches "user") shall be available as soon as analysis completes, before embeddings finish. | M |
| FR-036 | Semantic search shall combine vector similarity and keyword ranking (hybrid, reciprocal rank fusion), with filters for language, path prefix, file role, and symbol kind. | M |
| FR-037 | Each search result shall show file path, line range, enclosing symbol, a highlighted snippet, and a match type (keyword/semantic/both). Selecting a result opens the code viewer at that range. | M |
| FR-038 | The retrieval service used by AI features shall return chunks with provenance (file ID, path, lines, score) within a caller-specified token budget, and shall never return chunks from sensitive files or other projects. | M |
| FR-039 | Changing the embedding model shall mark existing project indexes as stale, and offer re-indexing. The previous index stays searchable until a new one completes (atomic swap). | M |
| FR-040 | Analysis shall be deterministic: re-analyzing identical input with the same app version produces identical facts (symbols, dependencies, technologies). | M |

### 7.3 Module 3: Project Overview

| ID | Requirement | Pri |
|---|---|---|
| FR-041 | The Overview shall list detected technologies grouped by category (language, framework, build, data, testing, tooling) with versions and evidence links that open the viewer at the evidence line. | M |
| FR-042 | The Overview shall summarise project structure: top-level directories with their detected role, file counts, and languages. | M |
| FR-043 | The Overview shall show main modules (FR-030 module graph nodes) ranked by size and centrality, each with its key components (top classes/files by fan-in). | M |
| FR-044 | The Overview shall present an architecture view: detected layers where recognisable (e.g. controller → service → repository → entity; pages/components/api/lib) and an interactive module dependency graph (zoom, pan, click a node to see its files). | M |
| FR-045 | The Overview shall list entry points (FR-031) with links to the code. | M |
| FR-046 | The Overview shall show complexity indicators, labelled as indicators and not quality judgements: total files and LOC, symbol count, external dependency count, largest files, longest methods/functions, highest fan-in/fan-out components, and approximate cyclomatic complexity (branch count) for the top 10 methods. | S |
| FR-047 | The Overview shall show indexing status: pipeline stage, progress, counts of indexed / ignored / sensitive / diagnostic files, last indexed time, and the embedding model used. | M |
| FR-048 | The Overview shall offer an AI-generated narrative summary, produced only from the deterministic facts (FR-041–FR-047) and retrieved README content, labelled "AI-generated", with validated citations and a regenerate action. If AI is unavailable, the rest of the Overview remains fully functional. | M |

### 7.4 Module 4: Learning Path

| ID | Requirement | Pri |
|---|---|---|
| FR-051 | Before generating a path, the system shall ask (skippable, with defaults): overall experience level (beginner/intermediate/advanced), familiarity with each detected major technology (none/basic/comfortable), an optional goal (free text, e.g. "prepare for my capstone defence"), and an optional focus area (directories or modules). | M |
| FR-052 | The system shall derive **concept candidates** deterministically from analysis facts using a curated concept catalogue (e.g. `@RestController` → "REST controllers"; `@Entity` → "ORM entity mapping"; `useEffect` → "React side effects"; `async/await` → "Asynchronous programming"). Each candidate carries its anchoring files/symbols. | M |
| FR-053 | The system shall generate a learning path as ordered modules → topics, using the configured lesson model with schema-constrained JSON output, from concept candidates, analysis facts, and FR-051 inputs. Output failing schema validation is retried once with errors, then reported as failed. | M |
| FR-054 | Each topic shall have: title, short description, 2–4 learning objectives (starting with an observable verb such as "explain", "identify", "trace"), difficulty (beginner/intermediate/advanced), estimated minutes, prerequisite topic IDs, concepts, and ≥ 1 source anchor (file, optional symbol, line range). | M |
| FR-055 | Every anchor shall be validated against the index (file exists, symbol exists if named, line range within file). Topics with no valid anchor are regenerated once. If still unanchored, they're kept only if they map to a catalogue concept and are labelled "General concept". Otherwise they're dropped. | M |
| FR-056 | Prerequisites shall form an acyclic graph, and topic order shall respect it. Cycles or forward references are repaired deterministically (cycle edges removed, order topologically sorted) and logged. | M |
| FR-057 | Personalisation: topics whose primary technology the user rated "comfortable" are marked optional. Beginner level adds foundational topics for detected languages/frameworks. A focus area prioritises topics anchored there. | M |
| FR-058 | Each topic shall have a status: not started, in progress, completed, skipped. Status changes automatically (opening a lesson → in progress; passing the topic quiz ≥ 70% or "mark complete" → completed) and manually. | M |
| FR-059 | Lessons shall be generated on demand per topic and cached, with the structure: concept explanation → walkthrough of the project's own code (code excerpts inserted verbatim from the anchored lines, not generated) → key takeaways → 2–3 check-your-understanding prompts. Citations are validated (FR-077 rules). **Amended 2026-11-29 (owner's UI/UX and AI engine briefs):** lessons also contain *why the code exists in this project*, a short *real-world analogy*, *common mistakes*, a *summary*, and *knowledge checks* (structure in `docs/ai/LESSON_GENERATION.md` §4). | M |
| FR-060 | Lesson actions: regenerate (the existing lesson stays until the new one succeeds), mark complete, ask the tutor about this lesson, open any anchor in Code Deep Dive, start the topic quiz. | M |
| FR-061 | A project has one active learning path. Generating a new path requires confirmation. The previous path is archived (read-only), with its progress and quiz history kept. | M |
| FR-062 | Path and lesson generation shall show progress (stage + elapsed time), be cancellable, and on failure show the reason with a retry action. A partially generated path is never shown as complete. | M |
| FR-063 | The user may edit the path: reorder topics within a module, hide a topic, rename a module. Edits persist and survive lesson regeneration. | C |

### 7.5 Module 5: Code Deep Dive

| ID | Requirement | Pri |
|---|---|---|
| FR-071 | The file explorer shall present a lazily loaded tree with file-type icons, language badges, ignored/sensitive/diagnostic markers, and a filter by name. | M |
| FR-072 | The code viewer shall be read-only, with syntax highlighting for Java/JS/TS and the common text formats of FR-021, line numbers, and a symbol outline for parsed files. | M |
| FR-073 | The user shall be able to select a class or method from the outline or by clicking its declaration, or select an arbitrary line range, as the target for an explanation. | M |
| FR-074 | Go-to-definition shall navigate from a reference to its declaration when the target is a resolved project symbol (from the index). Unresolved references do nothing and show no error. | S |
| FR-075 | The user shall be able to request an explanation of a file, symbol, or line range at a chosen depth (beginner / intermediate / advanced, defaulting from the FR-051 level). | M |
| FR-076 | An explanation shall contain: **Purpose** (what it does and *why it exists* in this project), **Step-by-step walkthrough** (referencing line ranges), **Concepts used** (each linkable), **Related code** (callers, callees, imports, and usages from the deterministic graph, not LLM-guessed), and **Watch out for** (pitfalls, edge cases). | M |
| FR-077 | Every citation in AI output shall be validated before display. Citations reference the evidence blocks given to the model (`[E3]`, `[E3:25-30]`) or a literal `[path:start-end]` (architecture ADR-8). The evidence ID must exist and the sub-range must lie within it, or the path must exist in the project, not be sensitive, and have the range within the file. Invalid citations are removed before display and logged with the model name. Valid citations render as links to the viewer. A "Sources" panel lists all retrieved context used. | M |
| FR-078 | Explanations shall stream token by token and be cancellable. The first token is shown within NFR-003 limits. | M |
| FR-079 | Selecting a concept shall show a short concept explanation, and link to the learning-path topic covering it if one exists. | S |
| FR-080 | The user shall be able to ask follow-up questions in a project-scoped tutor chat. Context includes the current selection, retrieved chunks, and recent conversation turns. Conversation history persists per project. | M |
| FR-081 | When retrieval finds no sufficiently relevant context (below a configurable score threshold), the tutor shall say it couldn't find supporting code in the project, and the UI shows a "Limited evidence" label. It shall not answer as if certain. | M |
| FR-082 | Explanations shall be cached per (target, content hash, depth, model) and invalidated on re-index. The user can force regeneration. | S |
| FR-083 | The system shall refuse to explain sensitive files or masked regions, with a message explaining why. | M |

### 7.6 Module 6: Practice Lab

| ID | Requirement | Pri |
|---|---|---|
| FR-091 | The system shall generate a quiz per topic with a configurable number of questions (default 5, range 3–10), using the configured quiz model. | M |
| FR-092 | Supported question types: multiple choice (single correct answer, 4 options), true/false, code-reading (a project snippet + question about its behaviour or role), explanation-based (free text), **short answer** (one phrase, deterministic positive match then rubric grading), and **debugging** (a question about a deterministically modified, clearly labelled version of project code; no execution). A default quiz mixes ≥ 2 types and includes ≥ 1 code-reading question when the topic has code anchors. *(Short answer and debugging added 2026-11-29 per the owner's AI engine brief; see `docs/ai/ASSESSMENT_ENGINE.md` §2.)* | M |
| FR-093 | Every question shall reference ≥ 1 validated source anchor. Code-reading snippets shall be inserted verbatim from the anchored file lines by the system. The model only supplies the line range. | M |
| FR-094 | Generated questions shall be validated: schema conformance, exactly one correct option for multiple choice, distinct options, resolvable anchors, no duplicate prompts within a quiz, a rubric with a model answer for free-text questions, and a **blind verification** pass in which a second model answers objective questions without the key. Questions whose verified answer differs from the key, or that are flagged ambiguous or unanswerable from the evidence, are dropped. Invalid questions are regenerated once and otherwise dropped. A quiz with fewer than 3 valid questions fails generation with a retry option. | M |
| FR-095 | Multiple-choice, true/false, and code-reading (when multiple choice) answers shall be graded deterministically. | M |
| FR-096 | Free-text answers (explanation, short answer without a deterministic match, debugging free text) shall be graded by the configured evaluation model **per rubric criterion** (met / partial / not met, with reasons), considering conceptual correctness, use of relevant evidence, reasoning, and completeness. The score on the discrete scale 0 / 0.5 / 1 is computed deterministically from the criterion judgements. Output includes teaching feedback, the identified misconception when applicable, and a **confidence level** (high / medium / low; borderline cases get one second opinion). AI evaluation is labelled as such and never presented as certain. | M |
| FR-097 | After submission, the user shall see per question: their answer, the correct answer or rubric and model answer, feedback, and links to the source evidence. The user can flag a grade as "I disagree". Flagged grades are recorded and excluded from mastery calculation (FR-114). | M |
| FR-098 | Quiz attempts (answers, scores, timestamps, model used) shall be stored. The user can retake the same quiz or generate a new quiz for the topic. | M |
| FR-099 | The system shall offer "Practice weak areas": a quiz built from concepts the user is weak in (FR-115), across topics. | S |
| FR-100 | If the evaluation model is unavailable, objective questions are graded immediately. Explanation-based answers are saved as "pending evaluation" and graded when AI becomes available, on the user's request. | M |
| FR-101 | Coding exercises (write or modify code, with tests run in a sandbox) are **out of MVP scope** (Phase 2). No UI element shall suggest they exist. | — |
| FR-102 | Each generated quiz question shall include one hint, generated together with the question, revealed only on request. Hint use is stored with the answer and shown in feedback. Hints don't change grading. Hints that reveal the answer are removed by validation. *(Requested in the owner's AI engine brief 2026-11-29.)* | S |

### 7.7 Module 7: Learning Progress

| ID | Requirement | Pri |
|---|---|---|
| FR-111 | The system shall record a learning history per project: lesson opened, lesson completed, explanation requested, quiz attempted (score), topic status changed. Each entry has a timestamp and a link to the item. | M |
| FR-112 | The Progress view shall show topic progress per module and overall (percentage of non-skipped, non-optional topics completed). | M |
| FR-113 | The Progress view shall list assessment history (quiz, date, score, model) with drill-down into individual answers and feedback. | M |
| FR-114 | The system shall compute a **concept mastery** score in [0, 1] per concept: a recency-weighted average of the user's question scores tagged with that concept, excluding flagged grades. A score is displayed only once ≥ 2 graded questions exist. | M |
| FR-115 | The system shall label concepts with mastery ≥ 0.8 as **strengths** and < 0.5 as **weak areas** (thresholds configurable). | M |
| FR-116 | The system shall recommend up to 3 next actions using deterministic, explainable rules: next unblocked topic in path order, topics covering weak concepts, completed topics not reviewed for ≥ 7 days. Each recommendation shows *why* it was made. | M |
| FR-117 | A home dashboard shall show, across projects: recent activity, per-project completion, and the top recommendation per project. | S |
| FR-118 | The user shall be able to reset progress for a project, with explicit confirmation. Reset clears topic status, attempts, and mastery, but not the project or its path. | S |
| FR-119 | Progress data shall persist across application restarts and upgrades (NFR-022). | M |

### 7.8 Module 8: Local AI Settings

| ID | Requirement | Pri |
|---|---|---|
| FR-131 | The user shall be able to configure the Ollama base URL (default `http://localhost:11434`) and test the connection. | M |
| FR-132 | The system shall list installed Ollama models with name, size, parameter count, quantisation, and family where available. | M |
| FR-133 | The user shall be able to assign a model per task: Tutor chat, Explanation, **Deep explanation** (advanced depth, files, architecture concepts), Lesson generation, Quiz generation, **Quiz verification**, Answer evaluation, Quick tasks, Embedding. Defaults: `qwen3:4b` for chat, explanation, lessons, and quizzes; `qwen2.5:7b` for deep explanation, quiz verification, and evaluation; `gemma3:4b` as the alternative lesson model; `llama3.2:3b` for quick tasks; `bge-m3` for embedding. Model availability is checked via Ollama before every inference. Assigning a model that isn't installed is rejected. Defaults are revisited with the M2 model evaluation (`docs/ai/MODEL_ROUTING.md`). | M |
| FR-134 | Changing the embedding model shall show a warning that indexes must be rebuilt (FR-039), and detect the new model's vector dimension by probe before accepting it. | M |
| FR-135 | A health check shall report: Ollama reachable (with version), each assigned model installed, and a probe per assigned model (a tiny generation or embedding) with latency. Results are shown per task with pass/fail and a fix hint. | M |
| FR-136 | A global status indicator shall show AI status (ready / degraded / unavailable) on every page and link to Settings. | M |
| FR-137 | Resource settings: maximum concurrent generations (default 1), model keep-alive duration, context window per task, and a "thinking" toggle for models that support it. | M |
| FR-138 | The Settings page shall show models currently loaded in Ollama with their memory usage, and allow unloading a model. | S |
| FR-139 | For a missing model, the system shall show the exact `ollama pull <model>` command to copy. The MVP does not download models itself. | M |
| FR-140 | A **Privacy & Data** page shall state what is stored, where (data directory path, database), that no telemetry is collected, and which network calls the app can make (Ollama URL, GitHub import). If the Ollama URL isn't a loopback address, a persistent warning shall state that code is sent to that host. | M |
| FR-141 | When AI is unavailable, all non-AI features (import, analysis, overview facts, explorer, keyword search, progress viewing) shall continue to work. AI actions are disabled with an explanation and a link to Settings. | M |
| FR-142 | The user shall be able to reset AI settings to defaults. | S |

### 7.9 Cross-cutting

| ID | Requirement | Pri |
|---|---|---|
| FR-151 | Every long-running operation (import, analysis, indexing, path/lesson/quiz generation) shall show stage, progress or elapsed time, and a cancel action, and survive navigation away from the page. | M |
| FR-152 | Every data view shall have explicit loading, empty, and error states. Error states include a retry action where retrying makes sense. | M |
| FR-153 | Every destructive action (delete project, regenerate path, reset progress, reset settings) shall require explicit confirmation stating what will be lost. | M |
| FR-154 | API errors shall be returned in a consistent structured format (problem details) with a user-safe message. Stack traces are never shown in the UI. | M |
| FR-155 | The data directory location shall be configurable (default `~/.codementor/data`). | M |
| FR-156 | The UI shall offer light and dark themes. **Dark is the default** (design direction, 2026-11-29). The user can choose Dark, Light, or System. | S |
| FR-157 | **[Declined by the owner at G9, 2026-12-01: learning stays project-scoped; the Dashboard covers cross-project needs]** The primary navigation shall include global sections Dashboard, My Projects, Learning Paths, Lessons, Practice Lab, Progress, and Settings. The learning sections are cross-project indexes that open the corresponding page of the selected project (UX_SPECIFICATION §2). | M |

---

## 8. Non-Functional Requirements

Reference machine: Apple Silicon, 10 CPU cores, 16 GB RAM, SSD, Ollama running natively. "Medium project" = ~1 000 source files / ~100 000 LOC.

### 8.1 Performance
| ID | Requirement |
|---|---|
| NFR-001 | Import + analysis (excluding embeddings) of a medium project completes in ≤ 2 minutes. A 2 000-file project's analysis stage completes in ≤ 60 s. |
| NFR-002 | File tree and file content API responses ≤ 300 ms (p95) for files ≤ 1 MB. Keyword search ≤ 500 ms (p95), hybrid search ≤ 1.5 s (p95, including query embedding) on a medium project. |
| NFR-003 | Time to first streamed token for explanations/chat ≤ 5 s with the model warm, and ≤ 30 s including a cold model load, on the reference machine with `qwen3:4b`. |
| NFR-004 | Embedding progress and throughput are reported at least every 5 seconds. The UI remains responsive during indexing. |

### 8.2 Reliability
| ID | Requirement |
|---|---|
| NFR-010 | Background jobs persist their state. After an application restart, interrupted jobs are shown as interrupted and can be resumed (indexing) or restarted (others). |
| NFR-011 | A failure in any single file (parse, encoding) never fails a project job (FR-032). |
| NFR-012 | LLM calls have timeouts (configurable per task), one automatic retry on transient errors, and schema-repair retry for structured output. Failures surface as actionable errors, never as silently empty content. |
| NFR-013 | No partial artefact (path, quiz, lesson) is persisted as complete after a failed generation. |

### 8.3 Security
| ID | Requirement |
|---|---|
| NFR-020 | Imported content is untrusted. The system never executes, builds, installs, or runs scripts from imported projects. |
| NFR-021 | All project file access goes through a single path guard that confines access to the project root and refuses symlinks. Verified by tests for every rule in `architecture/SECURITY_ARCHITECTURE.md` §3–§4. |
| NFR-022 | Database schema changes use versioned migrations, and never drop user data without an explicit migration reviewed by the owner. |
| NFR-023 | The backend binds to `127.0.0.1` by default. CORS allows only the configured frontend origin. Mutating requests require a custom header (CSRF mitigation). |
| NFR-024 | AI-generated and repository-derived Markdown is rendered with sanitisation (no raw HTML or scripts). |
| NFR-025 | The LLM has no tool access and cannot trigger side effects. Its output is only displayed or schema-validated (prompt-injection containment). |
| NFR-026 | No secrets or credentials are committed to the CodeMentor AI repository. Configuration secrets (if any are added later) come from the environment. |

### 8.4 Privacy
| ID | Requirement |
|---|---|
| NFR-030 | No telemetry, analytics, or crash reporting leaves the machine. |
| NFR-031 | The only outbound network destinations are the configured Ollama URL and, only during a user-initiated GitHub import, `api.github.com` and `codeload.github.com`. Verified by an automated test with outbound connections blocked except these. |
| NFR-032 | Sensitive files and masked secrets are never sent to any model (FR-015, FR-038). |
| NFR-033 | Deleting a project removes all its data from disk and database (FR-019). |

### 8.5 Scalability (local)
| ID | Requirement |
|---|---|
| NFR-040 | Supported project size: up to 5 000 indexable source files / 500 000 LOC with acceptable performance (analysis ≤ 5 min). Larger projects are allowed, with a warning and a suggestion to set a focus directory. |
| NFR-041 | Up to 20 projects stored without performance degradation of the projects list or search within a project. |

### 8.6 Maintainability
| ID | Requirement |
|---|---|
| NFR-050 | Backend module boundaries are enforced by automated architecture tests (Spring Modulith). |
| NFR-051 | New languages are added by implementing the `LanguageAnalyzer` interface, without changes to other modules. New LLM providers are added by implementing `LlmProvider`. |
| NFR-052 | Backend line coverage ≥ 70% overall and ≥ 90% for security-critical classes (path guard, ZIP extraction, URL validation, secret scanning, citation validation). |
| NFR-053 | Frontend API types are generated from the backend OpenAPI specification. |
| NFR-054 | README, `IMPLEMENTATION_STATUS.md`, and this PRD are updated in the same change as functional changes. |

### 8.7 Usability
| ID | Requirement |
|---|---|
| NFR-060 | A first-time user can import a project and reach the Overview without reading documentation (pilot task success ≥ 90%, G7). |
| NFR-061 | Error messages state what happened, why (if known), and what to do next. |
| NFR-062 | AI-generated content is always visually labelled as AI-generated, with its sources one click away. |

### 8.8 Local resource consumption
| ID | Requirement |
|---|---|
| NFR-070 | The application itself (backend JVM + PostgreSQL + frontend server), excluding Ollama, uses ≤ 2.5 GB RAM under normal use. |
| NFR-071 | By default at most one generation runs at a time, and models are unloaded after a configurable idle period (default 5 min). |
| NFR-072 | Embedding and analysis jobs use bounded thread pools (default ≤ half the CPU cores) so the UI and other apps remain usable. |
| NFR-073 | Disk usage per project is shown in the projects list. Index storage is ≤ 12× source size for typical projects, shown per project. *(Restated at gate G10, 2026-12-01: was ≤ 3×, which 1024-dimension float vectors can't meet; measured 9.7×, PERFORMANCE Run #2.)* |

### 8.9 Accessibility
| ID | Requirement |
|---|---|
| NFR-080 | Meets WCAG 2.1 AA for colour contrast, focus visibility, and keyboard operability of all primary actions. |
| NFR-081 | Interactive components have accessible names. Progress and status changes are announced to screen readers (ARIA live regions). |
| NFR-082 | No information is conveyed by colour alone (e.g. status uses icon + text). |

### 8.10 Error handling
| ID | Requirement |
|---|---|
| NFR-090 | All errors are logged server-side with a correlation ID. The UI shows the correlation ID in error details for troubleshooting. |
| NFR-091 | Logs never contain file contents from imported projects, secret values, or full LLM prompts at default log level. |
| NFR-092 | The frontend recovers from backend restarts without a full reload (queries retry with backoff). |

### 8.11 Compatibility
| ID | Requirement |
|---|---|
| NFR-100 | Host OS: macOS 14+ (Apple Silicon) is the primary target. Linux x86_64/arm64 and Windows 11 (via Docker Desktop/WSL2) are best-effort in the MVP. |
| NFR-101 | Browsers: latest two versions of Chrome, Edge, Firefox, Safari. |
| NFR-102 | Screen: fully usable at 1280×720 and above. Readable (not optimised) on tablets. Phones aren't a target. |
| NFR-103 | Runtime: Java 21, Node 24 LTS (or the pinned version), PostgreSQL 17 + pgvector, Ollama (version pinned as minimum in README). |
| NFR-104 | Analysed source: Java 8–21 syntax, ECMAScript 2015+ including JSX, TypeScript 4.x–5.x syntax including TSX. |

---

## 9. MVP Boundaries (summary)

Full detail and rationale: [MVP_SCOPE.md](MVP_SCOPE.md).

| Phase | Theme | Headline contents |
|---|---|---|
| **MVP** | Understand one project, locally | Modules 1–8 as specified (M and S requirements), Java/JS/TS, public GitHub, Ollama only |
| **Phase 2** | Practice & depth | Coding exercises (sandboxed), feature/request flow tracing, private GitHub (token), project refresh with progress migration, path editing, Python support |
| **Phase 3** | Breadth & sharing | Debugging labs, more languages, instructor mode / shared paths, multi-user, optional external LLM providers (explicit opt-in) |
| **Future** | Exploration | IDE extension, spaced-repetition scheduling, voice tutor, team onboarding analytics |

**Scope rule [Decision]:** anything not listed as M or S in §7 is out of the MVP. Adding scope requires owner approval and an update to MVP_SCOPE.md.

---

## 10. Acceptance Criteria

Each criterion becomes at least one automated test unless marked *(manual)*. Fixture projects referenced below live in the test suite: `spring-petshop` (Spring Boot + JPA), `express-todo` (Express + JS), `next-blog` (Next.js + TS), `mixed-monorepo` (Java backend + TS frontend).

### 10.1 Project Import
- **AC-IMP-01** Given a valid ZIP of `spring-petshop`, when I upload it, then the project reaches `READY`, the explorer shows all files, and metadata shows correct file counts and languages.
- **AC-IMP-02** Given a ZIP containing an entry `../../evil.txt`, when I upload it, then the import fails with "unsafe path in archive", no file exists outside the data directory, and no project record remains.
- **AC-IMP-03** Given a ZIP with an absolute-path entry, a symlink entry, or a nested ZIP, when I upload it, then absolute paths fail the import, symlinks are skipped and reported, and nested ZIPs are stored as binary and not extracted.
- **AC-IMP-04** Given a zip bomb (ratio > 100:1), when I upload it, then extraction aborts before exceeding the uncompressed limit, with a size-limit message, and partial files are deleted.
- **AC-IMP-05** Given a ZIP over 200 MB or with more than 50 000 entries, when I upload it, then it's rejected with the specific limit named.
- **AC-IMP-06** Given the URL `https://github.com/{owner}/{repo}` of a public repository, when I import it, then the project reaches `READY` and records the commit SHA. *(Integration test with WireMock; manual check against a real repository.)*
- **AC-IMP-07** Given `http://github.com/a/b`, `https://github.com.evil.com/a/b`, `https://gist.github.com/x`, `file:///etc/passwd`, or `https://169.254.169.254/`, when I submit it, then it's rejected before any network request.
- **AC-IMP-08** Given a GitHub 404 or 403 rate-limit response, when importing, then the user sees "Repository not found or private" or "GitHub rate limit reached, retry after {time}" respectively.
- **AC-IMP-09** Given a project containing `.env`, `id_rsa`, and a Java file with an AWS access key literal, when imported, then `.env` and `id_rsa` are flagged sensitive and their content isn't viewable, the AWS key is masked in the viewer, and none of these values appear in any chunk or LLM request (asserted by inspecting stored chunks and WireMock request bodies).
- **AC-IMP-10** Given an import in progress, when I click Cancel, then the job ends `CANCELLED` and all partial data is removed.
- **AC-IMP-11** Given an existing project, when I choose Delete, then a confirmation naming the project appears. On confirm, files, index, and learning data are removed. On cancel, nothing changes.
- **AC-IMP-12** Given a project already imported from the same archive, when I import it again, then a duplicate warning appears and, if I proceed, a separate project is created and the original is unchanged.

### 10.2 Project Intelligence
- **AC-INT-01** Given each fixture project, when analysis completes, then extracted symbols, resolved dependencies, technologies, and entry points match the golden files exactly.
- **AC-INT-02** Given `spring-petshop`, then technologies include Spring Boot (with version from `pom.xml`), Spring Data JPA, and JUnit, each with an evidence link to the declaring line.
- **AC-INT-03** Given `next-blog` with a `tsconfig` path alias `@/lib/*`, then imports using `@/lib/db` resolve to `src/lib/db.ts`.
- **AC-INT-04** Given a file with a syntax error, when analysed, then the job completes, the file has a diagnostic, and its content is still chunked by lines.
- **AC-INT-05** Given analysis is complete but embeddings are still running, when I search "owner repository", then keyword results are returned.
- **AC-INT-06** Given indexing is complete for `spring-petshop`, when I search "where are pets saved to the database", then the repository/service class handling pet persistence appears in the top 5. (Part of the retrieval test set; set-level target recall@10 ≥ 0.8.)
- **AC-INT-07** Given any query, then no result comes from a sensitive file or another project.
- **AC-INT-08** Given identical input analysed twice, then the extracted facts are identical.

### 10.3 Project Overview
- **AC-OV-01** Given a `READY` project, when I open the Overview, then technologies, structure, main modules, entry points, and indexing status are displayed from real analysis data. There are no placeholders.
- **AC-OV-02** Given `spring-petshop`, then the architecture view shows controller → service → repository layers, and the module graph is interactive (click a node shows its files).
- **AC-OV-03** Given Ollama is stopped, when I open the Overview, then everything except the AI narrative renders, and the narrative area explains AI is unavailable with a link to Settings.
- **AC-OV-04** Given an AI narrative is generated, then every citation in it links to an existing file and line range.

### 10.4 Learning Path
- **AC-LP-01** Given a `READY` project and completed onboarding, when I generate a path, then I get ≥ 1 module, each with ≥ 1 topic, and each topic has objectives, difficulty, estimated time, and ≥ 1 valid anchor or a "General concept" label.
- **AC-LP-02** Given generated topics, then no prerequisite cycle exists, and every topic appears after its prerequisites.
- **AC-LP-03** Given I rated Spring Boot "comfortable", then Spring Boot-specific topics are marked optional.
- **AC-LP-04** Given an LLM response that references a non-existent file `src/FakeService.java`, then that anchor is removed (validator unit test), and the topic is regenerated or labelled per FR-055.
- **AC-LP-05** Given I open a topic for the first time, then a lesson is generated, its code excerpts match the anchored source lines exactly, and the topic status becomes "in progress".
- **AC-LP-06** Given a lesson exists, when I regenerate it and generation fails, then the previous lesson is still shown, along with an error and a retry action.
- **AC-LP-07** Given an active path, when I generate a new one, then I must confirm, and the old path remains accessible as archived, with its progress.

### 10.5 Code Deep Dive
- **AC-DD-01** Given a parsed Java file, when I open it, then the viewer shows syntax highlighting and an outline of its classes and methods with correct line ranges.
- **AC-DD-02** Given I select a method and request an explanation, then the response streams and contains the Purpose, Walkthrough, Concepts, Related code, and Watch-out sections, and "Related code" lists only symbols present in the dependency graph.
- **AC-DD-03** Given the model outputs a citation to a non-existent path or out-of-range lines, then that citation isn't displayed (validator unit test + integration test with a stubbed model).
- **AC-DD-04** Given I ask the tutor about something not in the project (e.g. "how does the payment gateway work?" in `express-todo`), then the answer states no supporting code was found and shows "Limited evidence".
- **AC-DD-05** Given I select a sensitive file, then the Explain action is disabled with an explanation.
- **AC-DD-06** Given an explanation is streaming, when I click Stop, then generation stops within 2 s and the partial answer is kept, labelled "stopped".

### 10.6 Practice Lab
- **AC-QZ-01** Given a topic with code anchors, when I start its quiz, then I get 5 questions (default) of ≥ 2 types, including ≥ 1 code-reading question whose snippet matches the source verbatim.
- **AC-QZ-02** Given generated questions with two correct options or an unresolvable anchor, then those questions are regenerated or dropped, and fewer than 3 valid questions produces a generation error with retry.
- **AC-QZ-03** Given I answer a multiple-choice question, when I submit, then it's graded deterministically and the correct answer and source link are shown.
- **AC-QZ-04** Given I submit a free-text answer, then I receive a score in {0, 0.5, 1}, feedback, and (if wrong or partial) a misconception, plus the rubric and model answer.
- **AC-QZ-05** Given the evaluation model is unavailable, when I submit a quiz, then objective questions are graded and free-text answers show "pending evaluation". Once AI is back, I can grade them.
- **AC-QZ-06** Given I flag a grade as "I disagree", then the flag is stored and the answer doesn't affect concept mastery.
- **AC-QZ-07** *(evaluation)* Given the 50-answer labelled set, then grading agreement and consistency meet the G5 targets, recorded in `MODEL_EVALUATION.md`.

### 10.7 Learning Progress
- **AC-PR-01** Given I complete a lesson and pass its quiz with ≥ 70%, then the topic shows "completed" and module/overall percentages update.
- **AC-PR-02** Given I've answered ≥ 2 questions for a concept with average recency-weighted score < 0.5, then it appears under weak areas, and a recommendation links to a covering topic with a "why" explanation.
- **AC-PR-03** Given progress exists, when the application restarts, then all progress, history, and attempts are intact.
- **AC-PR-04** Given I reset progress and confirm, then topic statuses, attempts, and mastery are cleared, and the path and project remain.

### 10.8 Local AI Settings
- **AC-AI-01** Given Ollama is running with the default models, when I open Settings, then the installed models are listed and the health check passes for every task, with latencies.
- **AC-AI-02** Given Ollama is stopped, then the global indicator shows "AI unavailable", AI actions are disabled with explanations, and import/explorer/keyword search still work.
- **AC-AI-03** Given I assign `gemma3:4b` to lesson generation, then the setting persists across restarts and lesson generation requests use `gemma3:4b` (verified by WireMock request inspection).
- **AC-AI-04** Given I try to assign a model that isn't installed, then the assignment is rejected and the `ollama pull` command is shown.
- **AC-AI-05** Given I change the embedding model, then a re-index warning appears and existing indexes are marked stale, but they're still searchable until re-indexed.
- **AC-AI-06** Given I set the Ollama URL to a non-loopback host, then a persistent warning states that code will be sent to that host.
- **AC-AI-07** *(privacy)* Given outbound network access is blocked except to loopback, when I run import (ZIP), analysis, indexing, explanation, path generation, and quiz grading, then all succeed.

### 10.9 Cross-cutting
- **AC-X-01** Given any data view, when its request is loading, empty, or fails, then a loading indicator, an empty state with a next action, or an error with retry is shown respectively. *(Component tests per view.)*
- **AC-X-02** Given a long-running job, when I navigate away and return, then its current progress is still displayed.
- **AC-X-03** *(manual + automated a11y scan)* Primary flows are keyboard-operable, and automated accessibility checks report no WCAG AA violations on main pages.

---

## 11. Risks

| ID | Risk | Likelihood | Impact | Mitigation | Requirements |
|---|---|---|---|---|---|
| RISK-01 | **Hallucinated explanations**: plausible but wrong descriptions of what code does | High | High | Ground context in retrieved chunks + deterministic facts. "Related code" comes from the graph, not the LLM. Low-evidence disclosure. Explanations labelled AI-generated with sources. Human-rated evaluation set per model. Depth-appropriate, short prompts. | FR-076, FR-081, NFR-062, G3 |
| RISK-02 | **Incorrect source references**: citations to non-existent files or wrong lines | High | High | Mandatory citation validation before display (100% invariant). Code excerpts inserted verbatim by the system, never generated. Anchor validation for paths and quizzes. Invalid references logged per model to inform routing. | FR-055, FR-059, FR-077, FR-093 |
| RISK-03 | **Poor local model performance**: weak reasoning, invalid JSON, slow output from 3–7B models | High | High | Schema-constrained output + validation + repair retry. Deterministic analysis does the fact-finding. Per-task routing based on measured evaluation. Smaller, focused generation steps (path skeleton, then lessons on demand). Users can swap models. | FR-053, FR-094, FR-133, NFR-012, H5 |
| RISK-04 | **Model memory consumption** on a 16 GB machine (JVM + Postgres + browser + 7B model) | Medium | High | One concurrent generation by default. Keep-alive/unload controls. 4B default models, 7B only for evaluation. JVM heap cap. Measured resource budget (NFR-070). Loaded-model visibility. | FR-137, FR-138, NFR-070, NFR-071 |
| RISK-05 | **Large repository processing**: slow analysis or embedding, huge indexes | Medium | Medium | Default ignore rules. Per-file size cap. Bounded pools. Analysis usable before embeddings. Resumable, cancellable indexing with ETA. Size warning + focus directory beyond NFR-040. | FR-010, FR-012, FR-034, FR-035, NFR-040 |
| RISK-06 | **ZIP security**: zip slip, zip bombs, symlinks, nested archives | Medium | High | Streaming validation with real byte counting. Path normalisation + root confinement. Skip links. No nested extraction. Adversarial fixture tests. ≥ 90% coverage on these classes. | FR-002–FR-006, NFR-021, NFR-052 |
| RISK-07 | **GitHub API restrictions**: rate limits (unauthenticated), large repos, private repos | Medium | Low | 1–2 API calls per import. Specific error messages with reset time. Size limits while streaming. ZIP upload as a universal fallback. Private repos (token) in Phase 2. | FR-008, FR-009 |
| RISK-08 | **Parser limitations**: unsupported syntax, binding issues (Tree-sitter JNI on Java 21), dynamic JS patterns | Medium | Medium | JavaParser for Java (pure Java). Tree-sitter spike at the start of M4 with a documented fallback (TypeScript compiler API, parse-only). Per-file failure isolation. Diagnostics visible. Golden-file tests. | FR-032, NFR-051, NFR-104 |
| RISK-09 | **Assessment reliability**: inconsistent or unfair grading of free-text answers | Medium | High | Discrete 3-step scale. Rubric + model answer generated with the question. Evaluator sees the source. Low temperature. Consistency and agreement evaluation (G5). "I disagree" flag excluded from mastery. Objective question types preferred where possible. | FR-094, FR-096, FR-097, G5 |
| RISK-10 | **Poor learning experience**: generic or repetitive topics, overwhelming paths, slow waits | Medium | High | Concept catalogue anchors topics in real constructs. Personalisation inputs. Objectives with observable verbs. On-demand lessons (short waits instead of one long one). Streaming. Pilot study with SUS and relevance ratings. Iterate prompts against pilot feedback. | FR-051–FR-059, G4, G7 |
| RISK-11 | **Prompt injection** via text in imported repositories | Medium | Low–Med | LLM has no tools or side effects. Untrusted content delimited as data. Output validated and sanitised. | NFR-024, NFR-025 |
| RISK-12 | **Secret leakage** into the index or prompts through scanner false negatives | Medium | High | Layered detection (filename, patterns, entropy). Masking. Tests with real token formats. Documented as best-effort. Data stays local regardless (NFR-031). | FR-013–FR-015, NFR-032 |
| RISK-13 | **Scope creep** into Phase 2/3 features | Medium | Medium | MVP_SCOPE.md scope rule. Milestone gating with owner approval. | §9 |

---

## 12. Product Decisions & Open Questions

### 12.1 Key decisions in this PRD
1. **Local-only, single user, no login** in the MVP. `user_id` is reserved for later.
2. **Facts are deterministic, teaching is generative.** The LLM never decides what exists in the project.
3. **Citation validity is a hard invariant (100%)**, enforced by the system rather than by prompts.
4. **Code excerpts in lessons and quizzes are inserted by the system** verbatim from source. The LLM only chooses line ranges.
5. **GitHub import = public repositories via archive download only.** No `git clone`, no tokens in the MVP.
6. **Re-import never overwrites.** It creates a new project. In-place refresh with progress migration is Phase 2.
7. **One active learning path per project.** Old paths are archived, not deleted.
8. **Lessons and quizzes are generated on demand and cached**, not all at path creation, to keep waits short on local hardware.
9. **Free-text grading uses a discrete 0 / 0.5 / 1 scale** with rubric, model answer, source evidence, and user dispute.
10. **Recommendations are rule-based and explainable**, not LLM-generated.
11. **No telemetry.** Success metrics come from a consented pilot study, plus local data.
12. **The MVP does not pull models.** It shows the `ollama pull` command.
13. **Coding exercises are Phase 2.** The MVP Practice Lab is quizzes only.

### 12.2 Unresolved questions (owner input needed)
| # | Question | Default assumed until answered |
|---|---|---|
| Q1 | Who are the pilot participants, and can we recruit 5–8 people across the three personas? | Owner recruits from their student/developer network |
| Q2 | Is English the only UI and content language for the MVP, or is Khmer (or another language) needed for explanations? | English only. Prompts keep a language parameter for later. |
| Q3 | Should the MVP support Windows natively, or is Docker/WSL2 best-effort enough? | macOS primary, others best-effort |
| Q4 | Is 70% the right quiz pass mark for auto-completing a topic? | 70% |
| Q5 | Should the comprehension pre/post test (G1) be authored manually per pilot project or generated by the system? Generating it risks measuring the system with itself. | Authored manually by the pilot facilitator |
| Q6 | Should Python be the first Phase 2 language, or something else (e.g. C#, Go)? | Python |
| Q7 | Is a "Practice weak areas" quiz (FR-099, Should) important enough to make it Must? | Should |
| Q8 | Do you want an export of progress/learning history (e.g. a JSON or PDF report for a teacher) in the MVP? | Not in MVP (Phase 2) |

---

## Appendix A: Traceability to the master instructions' MVP items

| MVP item (PROJECT_INSTRUCTIONS) | Requirements |
|---|---|
| 1 ZIP import | FR-001–FR-006, FR-010–FR-020 |
| 2 GitHub import | FR-007–FR-009 |
| 3 Repository analysis | FR-021–FR-032, FR-040 |
| 4 File explorer | FR-071–FR-074 |
| 5 Code indexing | FR-033, FR-034, FR-039 |
| 6 Semantic search | FR-035–FR-038 |
| 7 Project overview | FR-041–FR-048 |
| 8 Learning path generation | FR-051–FR-057, FR-061, FR-062 |
| 9 Learning modules and topics | FR-054, FR-058–FR-060 |
| 10 Code Deep Dive | FR-071–FR-083 |
| 11 Source-grounded explanations | FR-076, FR-077, FR-081 |
| 12 Interactive quizzes | FR-091–FR-095, FR-098 |
| 13 Answer evaluation | FR-095–FR-097, FR-100 |
| 14 Progress tracking | FR-111–FR-119 |
| 15 Ollama configuration | FR-131, FR-137, FR-140 |
| 16 Local model selection | FR-132–FR-134, FR-139 |
| 17 Model health checks | FR-135, FR-136, FR-141 |
| 18 Responsive, polished UI | FR-151–FR-156, NFR-060–NFR-062, NFR-080–NFR-082, NFR-102 |
