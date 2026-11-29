# CodeMentor-AI

> **Don't just build with AI. Understand what you build.**

CodeMentor AI is a local-first learning platform. You import a software project (ZIP or public GitHub repo). It analyzes the code deterministically and uses local LLMs (via Ollama) to turn that code into grounded explanations, personalized learning paths, quizzes, and progress tracking. Everything runs on your machine, and no API keys are needed.

## Status

🚧 **Planning complete, implementation not started.** See [`docs/IMPLEMENTATION_STATUS.md`](docs/IMPLEMENTATION_STATUS.md).

## Planned stack

- **Frontend:** Next.js, TypeScript, Tailwind CSS, shadcn/ui, Monaco Editor, React Flow
- **Backend:** Java 21, Spring Boot (modular monolith, Spring Modulith), Spring Data JPA, Flyway
- **Data:** PostgreSQL + pgvector
- **AI:** Ollama (qwen3:4b, qwen2.5:7b, gemma3:4b, llama3.2:3b, bge-m3 embeddings), configurable per-task model routing
- **Code intelligence:** JavaParser (Java), Tree-sitter (JavaScript/TypeScript)

## Documentation

| Doc | Purpose |
|---|---|
| [Product spec](docs/PRODUCT_SPEC.md) | Users, journey, functional & non-functional requirements |
| [Architecture](docs/ARCHITECTURE.md) | Modules, data model, AI grounding, security, ADRs |
| [Roadmap](docs/ROADMAP.md) | Milestones, acceptance criteria, risks, dependencies |
| [Testing](docs/TESTING.md) | Test layers, fixtures, AI evaluation, definition of done |
| [Status](docs/IMPLEMENTATION_STATUS.md) | What works today |
| [Project instructions](docs/PROJECT_INSTRUCTIONS.md) | Master build instructions |

## Prerequisites (for upcoming milestones)

Docker, Java 21, Node 24+ with pnpm, and [Ollama](https://ollama.com) with the models above pulled.
