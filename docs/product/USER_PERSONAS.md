# CodeMentor AI — User Personas

Version 1.0 · 2026-11-29 · Companion to [PRD.md](PRD.md)

> **Evidence note.** These personas are **proto-personas**: assumptions built from the product vision, not from user research (none has been run yet). Every "frustration" and "need" below is a hypothesis to be confirmed or revised during the MVP pilot (PRD §2.4). Names are illustrative placeholders, not real people.

Each persona lists: profile, needs, goals, frustrations, scenarios, and expected value. Each scenario is mapped to the user stories (`US-xxx`) in [USER_STORIES.md](USER_STORIES.md) that serve it.

---

## Persona A: IT Student ("Dara")

### Profile
- Third- or final-year IT / Computer Science university student, or a bootcamp student.
- Knows programming fundamentals (variables, loops, OOP basics) and has completed introductory Java or JavaScript courses.
- Builds course assignments and a capstone project, often with a framework they've used for only a few weeks (e.g. Spring Boot, React, Next.js).
- Uses AI chat assistants and coding agents to generate substantial parts of their projects.
- Works on a personal laptop, sometimes with limited or metered internet and no budget for paid AI APIs.

### Needs
- Understand the code in their project well enough to explain it to a lecturer or examiner.
- Learn the concepts underneath framework "magic" (dependency injection, ORM mapping, routing, state).
- A clear starting point: which files matter and in what order to read them.
- A way to check their own understanding before a presentation or defence.
- Free and private: course code shouldn't need to be uploaded to a third-party service.

### Goals
- Pass the project defence and answer "why did you do it this way?" confidently.
- Actually learn the framework, not just finish the assignment.
- Be able to modify and debug the project themselves.

### Frustrations (hypotheses)
- "The AI wrote it, it works, but I can't explain how a request reaches the database."
- Tutorials use different example projects. Mapping them onto their own code is hard.
- Asking a chatbot gives answers that sometimes mention files or methods that don't exist in their project.
- No feedback on whether they truly understand something until the exam.
- Large generated projects feel overwhelming. They don't know where to start.

### User scenarios
| # | Scenario | Stories |
|---|---|---|
| A1 | **Two weeks before the capstone defence**, Dara imports the project ZIP, reads the Overview to see the architecture, and generates a learning path with the goal "prepare for my capstone defence". | US-001, US-010, US-016, US-020 |
| A2 | Dara doesn't understand why `PetController` never creates a `PetService` with `new`. They open the class in Code Deep Dive, select the constructor, and request a beginner-level explanation, which introduces dependency injection using their own code. | US-012, US-030, US-031, US-033 |
| A3 | Dara takes the quiz for the "JPA entity mapping" topic, gets a free-text answer marked partially correct, reads the feedback and misconception, and retakes later. | US-037, US-038, US-041, US-043 |
| A4 | The night before the defence, Dara checks the Progress page, sees "Transactions" as a weak area, and follows the recommendation. | US-045, US-047, US-048 |

### Expected value
- Can explain their own project's structure and main flows (PRD G1).
- Learns framework concepts in the context they'll be examined on.
- Practices with questions about their own code, privately and at no cost.

---

## Persona B: Junior Developer ("Sokha")

### Profile
- 0–2 years of professional experience, first or second developer job, or an intern.
- Comfortable with at least one language. New to the team's stack or to a large codebase (tens to hundreds of thousands of lines).
- Works on a company laptop. Company code may not be allowed to leave the machine or go to external AI services.
- Learns on the job between tickets. Time-constrained.

### Needs
- Fast orientation: what are the main modules, entry points, and layers?
- Find where a feature is implemented ("where is the order total calculated?").
- Learn the unfamiliar framework through the code they'll actually work on.
- Trustworthy answers with references they can verify, because acting on a wrong explanation costs real time.
- Privacy: tools that comply with "code must stay local" policies.

### Goals
- Become productive in the codebase quickly and pick up first tickets with confidence.
- Ask senior colleagues fewer basic questions.
- Build lasting understanding of the framework and the architecture.

### Frustrations (hypotheses)
- Documentation is outdated or missing. The architecture lives in senior developers' heads.
- Text search finds hundreds of matches. They don't know which ones matter.
- Framework conventions hide control flow (annotations, file-based routing).
- External AI tools are restricted by company policy, or give generic answers without project context.

### User scenarios
| # | Scenario | Stories |
|---|---|---|
| B1 | **First week on the job**, Sokha imports the service's repository from GitHub (public mirror) or as a ZIP, and studies the Overview's technology list, module graph, and entry points. | US-002, US-010, US-011, US-016, US-017 |
| B2 | Sokha searches "where are discount rules applied" in natural language, opens the top result in the viewer, and uses go-to-definition to follow the call chain. | US-012, US-013, US-050, US-051 |
| B3 | Sokha rated Spring Boot "comfortable" but Spring Security "none". The generated path marks Spring Boot basics optional and focuses on the security configuration in this codebase. | US-020, US-021, US-022 |
| B4 | Sokha asks the tutor "what happens when a token expires?". The answer cites the filter class and config lines, or says it found no supporting code. | US-034, US-035 |

### Expected value
- A reliable map of an unfamiliar codebase within the first session.
- Framework learning tied directly to the code they'll change.
- Verifiable answers without breaking company privacy rules (everything local).

---

## Persona C: AI-Assisted Developer ("Vannak")

### Profile
- Developer of any experience level (often mid-level or a self-taught builder) who relies heavily on AI coding agents to scaffold and implement features.
- Ships side projects, prototypes, or freelance work quickly. A large portion of the code was generated.
- Technically capable of reading code, but doesn't always take the time to review generated output deeply.
- Often already runs local models with Ollama, and cares about cost and privacy.

### Needs
- Verify generated code: does it do what was intended, and how?
- Understand unfamiliar libraries or patterns the agent chose.
- Identify parts of the codebase they don't understand before those parts break in production.
- Use their existing local models, configured for their hardware.

### Goals
- Own the code they ship: be able to debug and extend it without re-prompting the AI blindly.
- Grow real skills while keeping the speed AI provides.
- Keep their workflow local and free.

### Frustrations (hypotheses)
- "I accepted 2 000 lines from the agent and only skimmed them."
- When something breaks, they re-prompt the AI instead of reasoning, which sometimes makes it worse.
- General chat assistants lose project context and need everything pasted in.
- Most learning tools are aimed at beginners and feel slow and generic.

### User scenarios
| # | Scenario | Stories |
|---|---|---|
| C1 | **After an agent generates a new feature**, Vannak imports the updated project and uses Code Deep Dive at advanced depth on the generated files to review what they do and what to watch out for. | US-001, US-030, US-031, US-032 |
| C2 | Vannak configures CodeMentor to use `qwen2.5:7b` for explanations because their machine has spare memory, runs the health check, and checks loaded models. | US-053, US-054, US-055, US-056 |
| C3 | Vannak generates an advanced-level learning path, skips topics they already know, and focuses quizzes on the patterns the agent introduced. | US-020, US-024, US-026, US-037 |
| C4 | Vannak reviews the Privacy & Data page to confirm nothing leaves the machine before importing client code. | US-058 |

### Expected value
- Confidence that they understand, and can maintain, AI-generated code.
- Targeted learning on exactly the unfamiliar parts.
- Full control over local models and resource usage.

---

## Persona comparison

| Dimension | A: IT Student | B: Junior Developer | C: AI-Assisted Developer |
|---|---|---|---|
| Experience | Low | Low–medium | Medium (varies) |
| Typical project size | Small–medium (≤ 500 files) | Medium–large | Small–medium |
| Primary entry point | Learning Path | Overview + Search | Code Deep Dive |
| Preferred depth | Beginner | Intermediate | Advanced |
| Key trust requirement | Correct explanations to learn from | Verifiable references | Accurate review of generated code |
| Privacy driver | Cost + course code | Company policy | Client code + preference |
| Hardware | Personal laptop, 8–16 GB | Company laptop, 16–32 GB | Developer machine, 16 GB+ |
| Success signal | Defends project confidently | Picks up first tickets independently | Debugs and extends without re-prompting |

## Anti-personas (not designed for in the MVP)
- **Instructors managing a class**: there's no multi-user, assignment, or grading dashboard (Phase 3).
- **Teams wanting shared onboarding analytics**: no shared state (Future).
- **Non-programmers** learning to code from zero: the product assumes basic programming literacy.
- **Users needing cloud LLM quality**: the MVP is Ollama-only. External providers are a Phase 3 opt-in.

## Hardware note
Persona A may have an 8 GB laptop. The MVP's reference machine is 16 GB (PRD §8). Supporting 8 GB machines (smaller default models, e.g. `llama3.2:3b` for everything plus `bge-m3`) is noted as a question for the pilot rather than an MVP guarantee. See MVP_SCOPE.md.
