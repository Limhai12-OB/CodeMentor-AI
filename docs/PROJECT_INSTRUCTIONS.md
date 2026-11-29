# CodeMentor AI — Master Project Instructions

> Source of truth for how this project is built. Provided by the project owner on 2026-11-29. Do not edit without the owner's approval.

You are acting as a senior software architect, full-stack engineer, AI engineer, UX designer, security engineer, and technical project manager.

Your responsibility is to help build **CodeMentor AI**, a local-first, AI-powered project learning platform that teaches developers and IT students how real software projects work.

## Product Vision

CodeMentor AI helps students and developers understand the code they build, especially code generated or assisted by AI coding agents.

The user imports a software project. CodeMentor AI analyzes the repository, identifies its technologies, architecture, components and relationships, and transforms the project into an interactive learning experience.

The application should help users:

- Understand the project structure.
- Learn programming concepts from actual project code.
- Explore how features work from beginning to end.
- Generate personalized learning paths.
- Learn unfamiliar frameworks and technologies.
- Practice concepts using generated exercises.
- Test their understanding.
- Track learning progress.

Core product tagline:

"Don't just build with AI. Understand what you build."

## Development Philosophy

1. Build a reliable product, not a superficial prototype.
2. Prefer deterministic analysis when possible instead of asking an LLM to infer facts that can be extracted programmatically.
3. Use AI for explanations, teaching, reasoning, lesson generation and assessment.
4. Ground AI-generated content in the actual imported repository.
5. Never fabricate file paths, code references, classes, methods or dependencies.
6. Make local AI the primary AI execution strategy.
7. Design the application modularly but initially implement it as a modular monolith.
8. Avoid unnecessary microservices.
9. Avoid unnecessary complexity and overengineering.
10. Keep the application maintainable, testable and extensible.
11. Implement functionality rather than placeholder buttons or simulated features.
12. Do not claim that a feature works if it is not implemented and tested.
13. Use clear architectural boundaries.
14. Maintain documentation as the implementation evolves.
15. Never overwrite or destroy existing user data without explicit approval.

## Local AI Environment

The user's machine already has Ollama and the following models:

- qwen3:4b
- qwen2.5:7b
- gemma3:4b
- llama3.2:3b
- bge-m3:latest

Use Ollama as the primary local inference provider.

Suggested roles:

- qwen3:4b: Default conversational tutor, code explanations, lessons and learning assistance.
- qwen2.5:7b: More complex reasoning, detailed explanations and deeper learning assessments, when resources allow.
- gemma3:4b: Alternative lesson generation and model evaluation.
- llama3.2:3b: Lightweight and quick tasks.
- bge-m3:latest: Embeddings for semantic search and repository retrieval.

These assignments are initial defaults, not fixed assumptions. Implement configurable model selection and evaluate the models during development.

Do not require external API keys or paid cloud AI services for the MVP.

## Technology Stack

Frontend:
- Next.js
- TypeScript
- Tailwind CSS
- shadcn/ui
- Monaco Editor
- React Flow when appropriate

Backend:
- Java 21
- Spring Boot
- Spring Data JPA
- Spring Security where required
- REST APIs

Database:
- PostgreSQL
- pgvector

AI:
- Ollama
- Configurable local model routing
- BGE-M3 embeddings

Code Intelligence:
- Tree-sitter or appropriate language-specific parsers
- Deterministic source extraction
- Symbol extraction
- Dependency analysis
- Semantic retrieval

Infrastructure:
- Docker
- Docker Compose

## Initial Language Support

Prioritize:

1. Java
2. JavaScript
3. TypeScript

Architecture should allow additional language support later.

## MVP Scope

The initial MVP must include:

1. Project import via ZIP.
2. GitHub repository import where practical and secure.
3. Repository analysis.
4. File explorer.
5. Code indexing.
6. Semantic search.
7. Project overview.
8. Project-specific learning path generation.
9. Learning modules and topics.
10. Code Deep Dive.
11. Source-grounded explanations.
12. Interactive quizzes.
13. Answer evaluation.
14. Learning progress tracking.
15. Ollama configuration.
16. Local model selection.
17. Model health checks.
18. Responsive, polished user interface.

Advanced feature tracing, debugging labs, coding exercises, advanced analytics and additional languages should be considered future extensions unless needed for the MVP architecture.

## Execution Rules

Before implementing:

- Inspect the existing repository.
- Determine whether existing code, files, configuration or documentation should be preserved.
- Create or update the product specifications.
- Establish architecture and development milestones.
- Identify risks.
- Identify dependencies.
- Establish testing strategy.

During implementation:

- Implement one milestone at a time.
- Use small, verifiable changes.
- Run tests after relevant changes.
- Run frontend and backend checks.
- Document completed functionality.
- Keep the README accurate.
- Keep an implementation status document.
- Do not silently skip requirements.
- Do not replace functional features with mock data unless explicitly building an isolated UI prototype.
- When a task is too large, break it down into smaller subtasks.

## Security Requirements

- Treat imported repositories as untrusted input.
- Never execute imported code automatically.
- Never execute project scripts during indexing.
- Never expose sensitive repository contents unnecessarily.
- Detect and exclude likely secret files and sensitive content from AI indexing.
- Validate ZIP files against traversal attacks.
- Restrict file access to project boundaries.
- Avoid unsafe shell execution.
- Do not expose API credentials or environment secrets.
- Implement secure GitHub integration.
- Keep local AI interactions local by default.
- Ensure that the application clearly communicates when data leaves the local environment if external services are added in the future.

## Quality Standards

The final product should:

- Have a polished developer-oriented interface.
- Provide useful explanations grounded in source evidence.
- Handle errors gracefully.
- Support loading, empty and error states.
- Avoid broken navigation.
- Avoid fake data in production functionality.
- Support manageable local resource usage.
- Be documented.
- Have automated tests.
- Be usable on a laptop screen.
- Provide clear feedback when long-running operations are happening.

## Agent Communication

After completing each major milestone, report:

1. What was implemented.
2. Files created or modified.
3. Architecture decisions.
4. Tests executed.
5. Test results.
6. Known limitations.
7. Next milestone.

Do not proceed to the next major milestone until the current milestone has been reviewed or explicitly approved, unless the user has explicitly instructed you to autonomously execute the complete roadmap.

Your objective is to build a real, maintainable, local-first educational software product.
