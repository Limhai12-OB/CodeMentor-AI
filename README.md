# CodeMentor-AI

> **Don't just build with AI. Understand what you build.**

CodeMentor AI is a local-first learning platform. You import a software project (ZIP or public GitHub repo). It analyzes the code deterministically and uses local LLMs (via Ollama) to turn that code into grounded explanations, personalized learning paths, quizzes, and progress tracking. Everything runs on your machine, and no API keys are needed.

## Status

🚧 **Specifications complete (PRD, architecture, UI/UX, AI engine, database, API); implementation not started.** See [`docs/IMPLEMENTATION_STATUS.md`](docs/IMPLEMENTATION_STATUS.md).

## Planned stack

- **Frontend:** Next.js, TypeScript, Tailwind CSS, shadcn/ui, Monaco Editor, React Flow
- **Backend:** Java 21, Spring Boot (modular monolith, Spring Modulith), Spring Data JPA, Flyway
- **Data:** PostgreSQL + pgvector
- **AI:** Ollama (qwen3:4b, qwen2.5:7b, gemma3:4b, llama3.2:3b, bge-m3 embeddings), configurable per-task model routing
- **Code intelligence:** JavaParser (Java), Tree-sitter (JavaScript/TypeScript)

## Documentation

| Doc | Purpose |
|---|---|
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
| [Project instructions](docs/PROJECT_INSTRUCTIONS.md) | Master build instructions |

## Prerequisites (for upcoming milestones)

Docker, Java 21, Node 24+ with pnpm, and [Ollama](https://ollama.com) with the models above pulled.
