# CodeMentor-AI

> **Don't just build with AI. Understand what you build.**

CodeMentor AI is a local-first learning platform. You import a software project (ZIP or public GitHub repo). It analyzes the code deterministically and uses local LLMs (via Ollama) to turn that code into grounded explanations, personalized learning paths, quizzes, and progress tracking. Everything runs on your machine, and no API keys are needed.

## Status

🏷️ **v1.0.0 (MVP) released after gate G10.** All ten phases are implemented. Phase 10 hardened the release: a security review with a test-wide egress guard, accessibility, error-state and performance audits, scheduled retention, a migration upgrade test, a full-stack Docker profile, a user guide, and a full AI evaluation re-run with the final default models. Releases so far: [v0.1.0-alpha](docs/releases/v0.1.0-alpha.md) (explore), [v0.2.0-beta](docs/releases/v0.2.0-beta.md) (learn and practise), [v0.3.0-rc](docs/releases/v0.3.0-rc.md) (learning analytics); [v1.0.0 notes](docs/releases/v1.0.0.md) and the [changelog](CHANGELOG.md). Known limitations and open manual reviews are listed in the release notes. See [`docs/IMPLEMENTATION_STATUS.md`](docs/IMPLEMENTATION_STATUS.md), the [status tracker](docs/roadmap/STATUS_TRACKER.md), and the [security test report](docs/qa/SECURITY_TEST_REPORT.md).

## Quick start

Prerequisites: Java 21, Node 24 with pnpm (`corepack enable`), Docker, and [Ollama](https://ollama.com) running on the host with the default models (`ollama pull gemma3:4b qwen2.5:7b llama3.2:3b bge-m3`, plus `qwen3:4b` as a fallback; check them in Settings › AI & models). Full guide: [`docs/SETUP.md`](docs/SETUP.md).

```sh
./scripts/setup-env.sh                       # .env with random local DB passwords (git-ignored)
docker compose up -d db                      # PostgreSQL 17 + pgvector on 127.0.0.1:5432
(cd backend && ./mvnw spring-boot:run)       # API on http://127.0.0.1:8080
(cd frontend && pnpm install && pnpm dev)    # UI on http://localhost:3000   (separate terminal)
```

Or run everything in Docker: `docker compose --profile app up -d --build`.

Checks: `cd backend && ./mvnw verify` (needs Docker; `-Plive-ai` adds tests against your real Ollama) · `cd frontend && pnpm lint && pnpm typecheck && pnpm test && pnpm test:e2e`.

## Stack (pinned versions)

- **Backend:** Java 21, Spring Boot 4.2.0, Spring Modulith 2.2.0 (modular monolith), Spring Data JPA, Flyway, springdoc-openapi 3.2.1
- **Frontend:** Next.js 16.4.6, React 19.3, TypeScript (strict), Tailwind CSS 4.3, shadcn/ui (Radix), TanStack Query 5
- **Data:** PostgreSQL 17.12 + pgvector 0.8.7 (Docker image pinned by digest)
- **Import:** Apache Commons Compress (ZIP reading only), JGit (`.gitignore` parsing only); no process execution
- **AI:** Ollama 0.40.x REST API (JDK HttpClient, NDJSON streaming), JMustache prompt templates, networknt JSON Schema validator
- **Tests:** JUnit 5, Testcontainers, Vitest 5, Testing Library, MSW 3, Playwright 1.65, axe-core

## What you can do

- **Import** a Java, JavaScript or TypeScript project from a ZIP or a public GitHub URL. Nothing in it is executed, and secrets are hidden and masked.
- **Explore:** an overview with evidence, a code workspace with grounded explanations (every citation is checked), a project tutor, and hybrid search.
- **Learn:** a learning path generated from your code, and lessons that quote your project's own code.
- **Practise:** quizzes written from each topic's code and checked by a second model, graded by code or rubric, with disputes.
- **Track progress:** a dashboard, knowledge estimates shown as bands (never "mastered"), recommendations with their reasons, and history.

See the [**user guide**](docs/USER_GUIDE.md) for how it works and its limitations.

**Default models:**
- gemma3:4b: paths, lessons, explanations, tutor, quiz writing;
- qwen2.5:7b: deep explanations, quiz checking, grading;
- llama3.2:3b: quick tasks;
- bge-m3: search embeddings.

All of them can be changed in Settings → AI.

**Measured with these defaults** (16 GB Apple M4, [MODEL_EVALUATION Run #8](docs/MODEL_EVALUATION.md)): every citation shown is valid (1.00); hybrid search recall@10 0.93–1.00; 14/14 lessons with all parts; 13/14 quizzes created with 0.97 of questions valid; grading gives the same score on re-grade (1.00) and resisted 6/6 injection attempts. A lesson takes about 30 s, a quiz about 100 s, and the first explanation token about 1 s once the model is loaded. These are automated measures; the human quality ratings are still pending.

**Code intelligence:** JavaParser for Java, Tree-sitter for JavaScript and TypeScript. **UI:** Monaco editor and React Flow.

## Documentation

| Doc | Purpose |
|---|---|
| [**User guide**](docs/USER_GUIDE.md) | Using CodeMentor: import, explore, learn, practise, track progress, settings, privacy, limitations, troubleshooting |
| [QA reports](docs/qa/) | Acceptance-criteria coverage, security, accessibility and error-state audits, review sheets |
| [PRD](docs/product/PRD.md) | Problem, goals, modules, requirements (FR/NFR), acceptance criteria, risks |
| [Personas](docs/product/USER_PERSONAS.md) · [User stories](docs/product/USER_STORIES.md) · [MVP scope](docs/product/MVP_SCOPE.md) | Who it's for, what they need, what's in and out of the MVP |
| [System architecture](docs/architecture/SYSTEM_ARCHITECTURE.md) | Principles, containers, deployment, observability, ADRs, links to backend / frontend / AI / repository processing / security / API docs |
| [Design system](docs/design/DESIGN_SYSTEM.md) · [UX](docs/design/UX_SPECIFICATION.md) · [Screens](docs/design/SCREEN_SPECIFICATION.md) · [Interactions](docs/design/INTERACTION_SPECIFICATION.md) | Visual language, navigation, screen-by-screen specs, interaction rules, screen inventory and UI checklist |
| [AI engine](docs/ai/AI_PIPELINE.md) · [Model routing](docs/ai/MODEL_ROUTING.md) · [RAG](docs/ai/RAG_SPECIFICATION.md) · [Prompts](docs/ai/PROMPT_DESIGN.md) · [Lessons](docs/ai/LESSON_GENERATION.md) · [Assessment](docs/ai/ASSESSMENT_ENGINE.md) · [AI evaluation](docs/ai/AI_EVALUATION.md) | Local AI and learning engine: Ollama integration, routing on a 16 GB Mac, retrieval, prompts, lesson/quiz generation, grading, evaluation |
| [Database design](docs/database/DATABASE_DESIGN.md) · [ER diagrams](docs/database/ENTITY_RELATIONSHIPS.md) · [Indexing](docs/database/INDEXING_STRATEGY.md) | PostgreSQL + pgvector schema, relationships, lifecycles, indexes, retrieval queries, Flyway conventions |
| [API contracts](docs/api/API_CONTRACTS.md) | REST/SSE endpoints, DTOs, errors, pagination, idempotency, async jobs |
| [Implementation roadmap](docs/roadmap/IMPLEMENTATION_ROADMAP.md) · [Phases](docs/roadmap/PHASE_BREAKDOWN.md) · [Backlog](docs/roadmap/TASK_BACKLOG.md) · [Definition of done](docs/roadmap/DEFINITION_OF_DONE.md) · [**Status tracker**](docs/roadmap/STATUS_TRACKER.md) | Phases 0–10, gates and releases, 183 agent-sized tasks, done criteria, live progress |
| [Testing strategy](docs/architecture/TESTING_STRATEGY.md) | Test layers, fixtures, AI evaluation, security tests, CI, definition of done |
| [Status](docs/IMPLEMENTATION_STATUS.md) | What works today |
| [Setup](docs/SETUP.md) · [Development standards](docs/DEVELOPMENT_STANDARDS.md) | Local setup, troubleshooting, coding conventions, commit rules |
| [Project instructions](docs/PROJECT_INSTRUCTIONS.md) | Master build instructions |
