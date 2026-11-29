# CodeMentor AI — User Stories

Version 1.0 · 2026-11-29 · Companion to [PRD.md](PRD.md) and [USER_PERSONAS.md](USER_PERSONAS.md)

**Format:** "As a [user], I want [capability], so that [benefit]."
**Priority:** M = Must (MVP), S = Should (MVP if time allows), C = Could (post-MVP). Priorities match the linked FRs in PRD §7.
**Personas:** A = IT Student, B = Junior Developer, C = AI-Assisted Developer. "User" means any persona.
**Acceptance:** each story is accepted when its linked acceptance criteria (PRD §10) pass.

61 stories across 12 epics. Cross-cutting criteria AC-X-01 (loading/empty/error states), AC-X-02 (job progress) and AC-X-03 (accessibility) apply to every story with a UI.

---

## Epic 1: Importing projects

| ID | Story | Pri | Personas | FRs | ACs |
|---|---|---|---|---|---|
| US-001 | As a user, I want to import my project by uploading a ZIP file, so that I can start learning from it without any setup or account. | M | A, B, C | FR-001, FR-002, FR-016, FR-017 | AC-IMP-01 |
| US-002 | As a junior developer, I want to import a public GitHub repository by pasting its URL, so that I don't have to download and re-zip it myself. | M | B, C | FR-007, FR-008, FR-009 | AC-IMP-06, AC-IMP-07, AC-IMP-08 |
| US-003 | As a user, I want a clear explanation when an import is rejected (too large, unsafe, not found), so that I know exactly how to fix it. | M | All | FR-003, FR-005, FR-009, FR-018 | AC-IMP-02, AC-IMP-03, AC-IMP-04, AC-IMP-05, AC-IMP-08 |
| US-004 | As a user, I want to see import progress by stage and be able to cancel, so that I'm never left wondering whether the app is stuck. | M | All | FR-017, FR-018, FR-151 | AC-IMP-10, AC-X-02 |
| US-005 | As a user, I want secret files and credentials in my project automatically detected and excluded from AI processing, so that my keys and passwords never end up in an index or prompt. | M | All | FR-013, FR-014, FR-015 | AC-IMP-09 |
| US-006 | As a user, I want to see all my imported projects and delete ones I no longer need (with confirmation), so that I can manage disk space safely. | M | All | FR-019, FR-153 | AC-IMP-11 |
| US-007 | As a user, I want re-importing a project to create a separate copy and warn me about duplicates, so that I never lose my existing learning progress by accident. | M | All | FR-020 | AC-IMP-12 |
| US-008 | As a user, I want build output and dependencies (e.g. `node_modules`, `target`) ignored automatically but still visible, so that analysis focuses on my code without hiding anything. | M | All | FR-010, FR-011, FR-012 | AC-INT-01 |

## Epic 2: Project analysis

| ID | Story | Pri | Personas | FRs | ACs |
|---|---|---|---|---|---|
| US-009 | As a user, I want my project analyzed automatically after import without any of its code being executed, so that I get insights safely and without configuration. | M | All | FR-021–FR-032, FR-040, NFR-020 | AC-INT-01, AC-INT-03, AC-INT-04, AC-INT-08 |
| US-010 | As a student, I want to see which languages, frameworks, and libraries my project uses, with the exact file and line that proves each one, so that I know what I need to learn and can trust the list. | M | A, B | FR-021–FR-023, FR-029, FR-041 | AC-INT-02, AC-OV-01 |
| US-011 | As a junior developer, I want to see the project's entry points (main classes, server bootstrap, routes), so that I know where execution starts. | M | B | FR-027, FR-031, FR-045 | AC-INT-01 |

## Epic 3: Exploring files

| ID | Story | Pri | Personas | FRs | ACs |
|---|---|---|---|---|---|
| US-012 | As a user, I want to browse my project in a file tree and open files in a syntax-highlighted viewer, so that I can read code comfortably inside the learning tool. | M | All | FR-071, FR-072 | AC-DD-01 |
| US-013 | As a junior developer, I want to jump from a reference to its definition, so that I can follow a call chain through the codebase. | S | B, C | FR-074 | — (test added with FR-074) |
| US-014 | As a user, I want an outline of the classes and methods in the current file, so that I can navigate long files and pick a symbol to study. | M | All | FR-072, FR-073 | AC-DD-01 |
| US-015 | As a user, I want ignored, sensitive, and unparseable files clearly marked in the tree, so that I understand why some files are treated differently. | M | All | FR-071, FR-015, FR-032 | AC-IMP-09, AC-INT-04 |

## Epic 4: Project overview

| ID | Story | Pri | Personas | FRs | ACs |
|---|---|---|---|---|---|
| US-016 | As a student, I want a project overview showing structure, main modules, and architectural layers, so that I get a mental map before reading any code. | M | A, B | FR-042–FR-044 | AC-OV-01, AC-OV-02 |
| US-017 | As a junior developer, I want an interactive module dependency graph, so that I can see how parts of the system depend on each other. | M | B | FR-030, FR-044 | AC-OV-02 |
| US-018 | As a user, I want a short AI-written summary of the project based only on what was actually found in the code, with links to sources, so that I can understand the big picture in plain language. | M | All | FR-048 | AC-OV-03, AC-OV-04 |
| US-019 | As an AI-assisted developer, I want complexity indicators (largest files, longest methods, most-depended-on components), so that I know which parts deserve careful review. | S | C, B | FR-046 | — (test added with FR-046) |

## Epic 5: Learning paths

| ID | Story | Pri | Personas | FRs | ACs |
|---|---|---|---|---|---|
| US-020 | As a student, I want a learning path generated from my own project, organized into modules and topics, so that I learn in a sensible order using code I actually wrote. | M | A, B, C | FR-052–FR-055 | AC-LP-01, AC-LP-04 |
| US-021 | As a user, I want to tell the system my experience level, how familiar I am with each detected technology, and my goal, so that the path fits me. | M | All | FR-051 | AC-LP-03 |
| US-022 | As a junior developer, I want topics on technologies I already know marked optional, so that I can focus on what's new to me. | M | B, C | FR-057 | AC-LP-03 |
| US-023 | As a student, I want each topic to show its learning objectives, difficulty, estimated time, and prerequisites, so that I know what I'll learn and what to study first. | M | A | FR-054, FR-056 | AC-LP-01, AC-LP-02 |
| US-024 | As a user, I want to mark topics as completed or skipped, so that the path reflects what I already know. | M | All | FR-058 | AC-PR-01 |
| US-025 | As a user, I want to generate a new path while keeping the old one (and its progress) archived, so that I can start fresh after my goals change without losing history. | M | All | FR-061, FR-153 | AC-LP-07 |

## Epic 6: Lessons

| ID | Story | Pri | Personas | FRs | ACs |
|---|---|---|---|---|---|
| US-026 | As a user, I want a lesson for each topic that explains the concept and then walks through where it appears in my project, so that I can connect theory to my code. | M | All | FR-059 | AC-LP-05 |
| US-027 | As a student, I want code shown in lessons to be exactly the code from my files, with links to open it, so that I'm never taught from code that isn't really there. | M | A | FR-059, FR-060, FR-077 | AC-LP-05 |
| US-028 | As a user, I want to regenerate a lesson I didn't find helpful without losing the current one if regeneration fails, so that I can try for a better explanation safely. | M | All | FR-060, FR-062 | AC-LP-06 |
| US-029 | As a user, I want to ask the tutor a question about the lesson I'm reading, so that I can clear up confusion immediately. | M | All | FR-060, FR-080 | AC-DD-04 |

## Epic 7: Code explanations (Deep Dive)

| ID | Story | Pri | Personas | FRs | ACs |
|---|---|---|---|---|---|
| US-030 | As a student, I want to select a file, class, method, or lines of code and ask for an explanation, so that I understand exactly the part that confuses me. | M | A, C | FR-073, FR-075, FR-083 | AC-DD-02, AC-DD-05 |
| US-031 | As a user, I want explanations to tell me what the code does, why it exists in this project, how it works step by step, and which other files it connects to, so that I understand it in context. | M | All | FR-076 | AC-DD-02 |
| US-032 | As an AI-assisted developer, I want to choose the explanation depth (beginner/intermediate/advanced), so that I'm not slowed down by basics or lost in details. | M | C, A | FR-075 | AC-DD-02 |
| US-033 | As a student, I want concepts mentioned in an explanation (e.g. "dependency injection") to be clickable, so that I can learn them and find the related learning topic. | S | A | FR-079 | — (test added with FR-079) |
| US-034 | As a junior developer, I want to ask follow-up questions in a chat that knows my project, so that I can explore a topic in conversation. | M | B, All | FR-080 | AC-DD-04 |
| US-035 | As a user, I want every code reference in an answer to be a verified link, and to be told when the tutor found no supporting code, so that I can trust what I'm told. | M | All | FR-077, FR-081 | AC-DD-03, AC-DD-04, AC-OV-04 |
| US-036 | As a user, I want explanations to stream as they're written and be stoppable, so that I can start reading immediately and stop irrelevant answers. | M | All | FR-078 | AC-DD-06 |

## Epic 8: Quizzes

| ID | Story | Pri | Personas | FRs | ACs |
|---|---|---|---|---|---|
| US-037 | As a student, I want a quiz for each topic, so that I can check whether I really understood it. | M | A, C | FR-091, FR-092, FR-094 | AC-QZ-01, AC-QZ-02 |
| US-038 | As a student, I want code-reading questions that use real snippets from my project, so that I practice understanding the code I'll be asked about. | M | A | FR-092, FR-093 | AC-QZ-01 |
| US-039 | As a user, I want immediate, correct grading of multiple-choice questions with a link to the relevant code, so that I learn from mistakes right away. | M | All | FR-095, FR-097 | AC-QZ-03 |
| US-040 | As a user, I want to retake a quiz or get a fresh set of questions, so that I can practice until I'm confident. | M | All | FR-098 | — (integration test) |

## Epic 9: Answer evaluation

| ID | Story | Pri | Personas | FRs | ACs |
|---|---|---|---|---|---|
| US-041 | As a student, I want my written explanations evaluated with a score and specific feedback, so that I can practice explaining concepts the way I'd have to in a defence. If AI is offline, I want my answers saved for grading later. | M | A | FR-096, FR-100 | AC-QZ-04, AC-QZ-05, AC-QZ-07 |
| US-042 | As a user, I want to see the rubric and a model answer after grading, so that I understand what a complete answer looks like. | M | All | FR-097 | AC-QZ-04 |
| US-043 | As a student, I want the evaluator to name the misconception in a wrong or partial answer, so that I know precisely what to fix. | M | A | FR-096 | AC-QZ-04 |
| US-044 | As a user, I want to dispute a grade I think is wrong, so that an unfair AI grade doesn't distort my progress. | M | All | FR-097, FR-114 | AC-QZ-06 |

## Epic 10: Progress tracking

| ID | Story | Pri | Personas | FRs | ACs |
|---|---|---|---|---|---|
| US-045 | As a student, I want to see my progress per module and overall, so that I know how much of my project I've covered. | M | A, All | FR-112 | AC-PR-01 |
| US-046 | As a user, I want a history of what I studied and my quiz results, so that I can review past work. | M | All | FR-111, FR-113 | AC-PR-03 |
| US-047 | As a student, I want my strengths and weak areas identified from my quiz results, so that I know what to revisit. | M | A | FR-114, FR-115 | AC-PR-02 |
| US-048 | As a user, I want up to three recommended next steps, each with a reason, so that I always know what to do next. | M | All | FR-116 | AC-PR-02 |
| US-049 | As a student, I want a practice quiz focused on my weak areas, so that I can improve where it matters most. | S | A | FR-099 | — (test added with FR-099) |
| US-061 | As a user, I want to reset my progress on a project (with confirmation), so that I can relearn it from scratch. | S | All | FR-118, FR-153 | AC-PR-04 |

## Epic 11: Semantic search

| ID | Story | Pri | Personas | FRs | ACs |
|---|---|---|---|---|---|
| US-050 | As a junior developer, I want to search my project in natural language (e.g. "where are discounts applied"), so that I can find feature code without knowing its names. | M | B, All | FR-034, FR-036 | AC-INT-06, AC-INT-07 |
| US-051 | As a user, I want each search result to show the file, lines, symbol, and a snippet, and open in the viewer when clicked, so that I can judge and inspect results quickly. | M | All | FR-037 | AC-INT-06 |
| US-052 | As a user, I want keyword search to work as soon as analysis finishes and to see indexing progress, so that I'm not blocked while embeddings are computed. | M | All | FR-035, FR-047 | AC-INT-05 |

## Epic 12: Model configuration

| ID | Story | Pri | Personas | FRs | ACs |
|---|---|---|---|---|---|
| US-053 | As an AI-assisted developer, I want to point CodeMentor at my Ollama instance and see my installed models, so that I can use the models I already have. | M | C, All | FR-131, FR-132 | AC-AI-01 |
| US-054 | As an AI-assisted developer, I want to choose which model handles each task (chat, explanations, lessons, quizzes, grading, embeddings), so that I can balance quality and speed on my hardware. | M | C | FR-133 | AC-AI-03, AC-AI-04 |
| US-055 | As a user, I want a health check that tells me whether each assigned model works and how fast it responds, so that I can fix problems before I start learning. | M | All | FR-135, FR-136 | AC-AI-01 |
| US-056 | As an AI-assisted developer, I want to control concurrency, keep-alive, and context size, and see which models are loaded, so that CodeMentor doesn't exhaust my machine's memory. | M | C | FR-137, FR-138 | — (integration test) |
| US-057 | As a user, I want to be warned that changing the embedding model requires re-indexing, so that search doesn't silently break. | M | C | FR-134, FR-039 | AC-AI-05 |
| US-058 | As a user, I want a clear statement of what data is stored and that nothing leaves my machine, so that I can safely import private or client code. | M | C, B | FR-140, NFR-030, NFR-031 | AC-AI-06, AC-AI-07 |
| US-059 | As a user, I want the rest of the app to keep working when Ollama is down, with clear messages on AI features, so that I can still browse and search my project. | M | All | FR-136, FR-141 | AC-AI-02, AC-OV-03 |
| US-060 | As a user, I want the exact command to install a missing model, so that I can fix configuration problems quickly. | M | All | FR-139 | AC-AI-04 |

---

## Story map: core journey (MVP walking skeleton)

```
Set up AI      Import         Orient          Explore             Learn            Practice         Track
─────────      ──────         ──────          ───────             ─────            ────────         ─────
US-053         US-001/002     US-010          US-012              US-021           US-037           US-045
US-055         US-004         US-016          US-030/031          US-020           US-039           US-047
               US-005         US-018          US-035              US-026           US-041           US-048
               US-009         US-052          US-050/051          US-027           US-042
```

Delivery order follows the roadmap (`docs/ROADMAP.md`): Set up AI (M2) → Import + Explore files (M3) → Orient (M4) → Search (M5) → Explanations (M6) → Learn (M7) → Practice (M8) → Track (M9).
