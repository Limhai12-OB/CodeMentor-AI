# CodeMentor AI — Teaching Content Generation (Learning Paths, Lessons, Explanations)

Version 1.0 · 2026-11-29 · Part of the [AI engine set](AI_PIPELINE.md) · PRD FR-051–062, FR-075–083 · Prompts per [PROMPT_DESIGN.md](PROMPT_DESIGN.md) · Context per [RAG_SPECIFICATION.md](RAG_SPECIFICATION.md) §8

## 1. Strategy: progressive, evidence-first generation
Small local models produce better output from **small, focused requests**. So we never generate a whole curriculum in one request:

```mermaid
flowchart LR
    A[1. Concept candidates<br/>deterministic, no LLM] --> B[2. Path outline<br/>1 structured call:<br/>modules + concept assignment]
    B --> C[3. Module detailing<br/>1 structured call per module:<br/>topics, objectives, anchors]
    C --> D[4. Lesson on demand<br/>1 streamed call when a topic is opened]
    D --> E[5. Prefetch next lesson<br/>background, idle-only, cancellable]
    D --> F[6. Quiz on demand<br/>ASSESSMENT_ENGINE]
```
- Steps 2–3 run as one `GENERATE_PATH` job with per-module progress ("Writing module 2 of 5…").
- Facts that can be known deterministically (title source, anchors, prerequisites graph checks, difficulty bounds, code excerpts) are **never** left to the model.
- Every generated artefact records `model`, `prompt_template_id@version`, `index_version_id`, and the evidence IDs used. Cached content is invalidated lazily when any of these change.

## 2. Concept candidates (deterministic, FR-052)
`ConceptCatalogue` = versioned rules (`learning/src/main/resources/concepts/*.yaml`) mapping **facts → concepts**, each with a difficulty prior, prerequisites between concepts, and a technology tag.

| Rule (example) | Fact pattern | Concept | Difficulty prior | Prereq concepts |
|---|---|---|---|---|
| `spring.di.constructor` | Constructor params on `@Service/@Component/@RestController` classes | Dependency injection | Beginner | Classes & objects |
| `spring.rest.controller` | `@RestController` + route mappings | REST controllers & routing | Beginner | HTTP basics |
| `jpa.entity` | `@Entity` types | ORM entity mapping | Beginner | Classes, Relational tables |
| `jpa.relationship` | `@OneToMany/@ManyToOne…` | Entity relationships | Intermediate | ORM entity mapping |
| `spring.data.repository` | Interface extends `JpaRepository<E,ID>` | Spring Data repositories | Beginner | ORM entity mapping |
| `spring.tx` | `@Transactional` | Transactions | Intermediate | Spring Data repositories |
| `spring.validation` | `@Valid`, `jakarta.validation` annotations | Input validation | Intermediate | REST controllers |
| `spring.security.filterchain` | `SecurityFilterChain` bean | Security filter chain | Advanced | DI, HTTP |
| `react.component` | Components returning JSX | React components & props | Beginner | JS functions |
| `react.effect` | `useEffect` usage | Side effects in React | Intermediate | React state |
| `react.state` | `useState`/`useReducer` | Component state | Beginner | React components |
| `next.app-router` | `app/**/page.tsx` files | File-based routing (App Router) | Beginner | React components |
| `next.server-client` | `"use client"` directives + server components | Server vs client components | Intermediate | File-based routing |
| `express.middleware` | `app.use(fn)` | Middleware pipeline | Intermediate | HTTP basics |
| `js.async` | `async/await`, Promises | Asynchronous programming | Intermediate | Functions |
| `ts.types` | Interfaces/type aliases used in signatures | Static typing with TypeScript | Beginner | — |
| `test.unit` | JUnit/Jest/Vitest test files | Unit testing | Beginner | — |

Each candidate stores **anchors** (file, symbol, lines) ranked by centrality (fan-in) and clarity (shorter, well-named symbols first), max 5 per concept, IDs `A1…An` for the LLM. Foundational language concepts are added when the learner is a Beginner (FR-057). Concepts with no project anchors exist only as "General concept" topics.

## 3. Learning path generation

### 3.1 Step 2: outline (structured, `LESSON_GENERATION`)
Input facts: learner profile (level, per-technology familiarity, goal, focus paths), technologies, module summaries (name, layer, size), and concept candidates (key, label, difficulty prior, prereqs, anchor IDs with symbol signatures, **no code bodies**).

Schema `path-outline.schema.json`:
```json
{
  "type": "object", "additionalProperties": false,
  "required": ["modules"],
  "properties": {
    "modules": { "type": "array", "minItems": 1, "maxItems": 8, "items": {
      "type": "object", "additionalProperties": false,
      "required": ["title", "summary", "concepts"],
      "properties": {
        "title":    { "type": "string", "maxLength": 80 },
        "summary":  { "type": "string", "maxLength": 300 },
        "concepts": { "type": "array", "minItems": 1, "maxItems": 8, "items": { "type": "string" } }
      } } }
  }
}
```
Semantic validation: every concept key exists in the candidates. Each candidate is used at most once. Unassigned candidates with project anchors go to an "Additional topics" module. Modules are ordered so that concept prerequisites come earlier (deterministic reorder if violated).

### 3.2 Step 3: module detailing (structured, one call per module)
Schema `module-topics.schema.json` (abridged):
```json
{
  "topics": [ {
    "concept": "spring.tx",
    "title": "Transactions in PetService",
    "description": "≤ 200 chars",
    "objectives": ["Explain …", "Identify …"],
    "difficulty": "beginner | intermediate | advanced",
    "estMinutes": 15,
    "prerequisites": ["spring.data.repository"],
    "anchors": ["A12", "A14"]
  } ]
}
```
Semantic validation & deterministic post-processing:
| Check | Action on failure |
|---|---|
| `concept` from this module's assignment | Drop topic |
| Objectives: 2–4, start with an allowed verb (explain, identify, trace, describe, compare, predict, modify-in-thought, distinguish) | Repair: drop invalid ones. If < 2 remain → regenerate module once |
| `difficulty` within ±1 level of the concept's prior | Clamp to prior ±1 |
| `estMinutes` 5–40 | Clamp |
| `anchors` ⊆ the concept's anchor IDs (FR-055) | Remove unknown IDs. If none left → use the top deterministic anchor. If the concept has none → "General concept" |
| `prerequisites` → map concept keys to topic IDs | Unknown dropped. Cycles repaired (topological order, cycle edges removed) (FR-056) |
| Personalisation (FR-057) | Deterministic: optional flag for "comfortable" technologies. Focus-path boost reorders within module |

Final path is persisted atomically: `GENERATING` → `ACTIVE`, previous path → `ARCHIVED` (FR-061). If any module fails twice, the job fails and the previous active path stays (NFR-013).

### 3.3 Implemented (Phase 5), with the decisions taken
- **Concept candidates:** `learning/src/main/resources/concepts/catalogue.yaml` (`concepts-1`) has 29 rules for Java/Spring and JS/TS/React/Next/Express/Nest, plus testing. It also defines foundational concepts (`java.basics`, `js.basics`, `http.basics`) that are added only for Beginner learners. Candidates are computed when a path is generated (always from the current analysis) and stored in `concept_candidate`.
- **Foundations module:** foundational concepts the model didn't place get their own leading "Foundations" module. Merging them into the model's first module created false module dependencies (and cycles) that blocked prerequisite ordering.
- **Missing topics:** if the model leaves out a concept assigned to a module, a deterministic topic is added: the catalogue label, two objectives, the top anchor and 15 minutes. The concept is never silently lost.
- **Objectives:** if fewer than 2 valid objectives remain after the one regeneration the spec requires, deterministic objectives fill the gap instead of failing the whole path. The job fails only when a model call stays schema-invalid after its repair attempt and one retry (NFR-013: the previous path stays active).
- **Anchors:** model-chosen anchor ids are restricted to the concept's own ids, and every anchor is validated against the index (`AnchorValidator`, FR-055) before saving. Topic views re-link anchors by symbol name after a re-analysis and mark them invalid if the symbol is gone.
- **Repairs are logged** per path (job counter `repairs`, one log line each) for the evaluation.

- **Topic titles (P7-11):** `module.topics` v3 asks for "<the concept> in <a class or file from the anchors>" without a concrete example, because concrete example words were copied into other projects' titles. `PathPlanner.groundedTitle` falls back to the catalogue label in two cases: the title names a class-like identifier found in none of the project's anchors, or the title shares no word with its concept.

## 4. Lesson generation (FR-059, FR-060)

### 4.1 Lesson content model
| Field | Source | Notes |
|---|---|---|
| Title | **Topic** (deterministic) | |
| Learning objectives | **Topic** | 2–4 |
| Prerequisites | **Topic** + their status (progress module) | Shown with status. Advisory |
| Difficulty, estimated time | **Topic** | |
| Relevant code references | **Topic anchors** + validated citations | Clickable |
| Concept explanation | Generated | Depth per profile/level |
| Why the code exists (in this project) | Generated | Grounded in evidence/facts |
| Project-specific implementation | Generated + **verbatim excerpts** (`{{excerpt:E#:a-b}}`) | Code is never generated |
| Step-by-step walkthrough | Generated, citations required | |
| Real-world analogy | Generated, short, marked as analogy | Requested in the owner's UI/UX and AI briefs (FR-059 amendment) |
| Common mistakes | Generated, 2–4 items, project-cited where applicable | Requested in the owner's UI/UX and AI briefs (FR-059 amendment) |
| Knowledge checks | Generated: 2–3 Q&A, ungraded self-checks | Parsed from a strict format (§4.3) |
| Summary | Generated: 3–5 bullet takeaways | |

### 4.2 Lesson prompt (`lesson.generate` v1, streamed, `LESSON_GENERATION`)
Context recipe: topic (facts: objectives, concepts, difficulty, prerequisites titles) + **anchor evidence** (full bodies, P0) + structural neighbours of anchors (P2) + 2–4 retrieved related chunks (P3) + relevant docs (P4). Budget per RAG_SPECIFICATION §8.1.

```
<task>
Write a lesson that teaches "{{topic_title}}" using the learner's own project. {{depth_instruction}}
Objectives the lesson must achieve: {{objectives}}.
Use exactly these sections in this order:
## The concept
Explain the idea in general terms first. You may include at most one short general code
example; label it "General example (not from your project)".
## Why it exists in this project
What problem it solves here, grounded in the evidence [E#].
## How this project implements it
Walk through the project's code. To show code, write a placeholder on its own line:
{{excerpt:E#:start-end}} — the application inserts the real code. Do not copy code yourself.
## Step-by-step walkthrough
Numbered steps following the execution or data flow, citing [E#:start-end].
## Real-world analogy
2–4 sentences. Say where the analogy stops matching.
## Common mistakes
2–4 bullets. Cite the project where a mistake could happen here.
## Summary
3–5 bullet takeaways.
## Check yourself
2–3 questions in exactly this format:
Q: <question>
A: <answer in 1–3 sentences, citing [E#] if about the project>
</task>
<facts>{{facts_json}}</facts>
{{evidence_blocks}}
Reminder: follow <task>. Cite as [E#] or [E#:start-end]. Use excerpt placeholders for code.
```

### 4.3 Post-processing & validation
1. **Streaming:** sections render progressively in the Lesson UI. Citations are canonicalised in-stream. Excerpt placeholders are rendered once complete.
2. **Section parse:** split on `## ` headings. Matching is lenient (case-insensitive, synonyms such as "In your project" → "How this project implements it").
3. **Required sections:** *The concept*, *How this project implements it*, *Step-by-step walkthrough*, *Summary*. Missing any → one regeneration (non-streamed fallback, user sees "Improving the lesson…"). Still missing → `INVALID_OUTPUT`, and the previous lesson is kept (FR-060).
4. **Optional sections** (*analogy*, *common mistakes*, *check yourself*): if missing or unparsable, a follow-up `QUICK_TASK` structured call fills only that part (`lesson-addon.schema.json`). If that fails, the section is omitted silently (logged).
5. **Excerpt validation:** placeholders must reference evidence IDs and in-range lines. Invalid ones are removed. A lesson for an anchored topic must contain ≥ 1 valid excerpt, else regenerate once.
6. **Grounding check:** cited evidence IDs ∪ excerpt IDs must include ≥ 1 anchor evidence block (the lesson must actually teach from the anchors).
7. **Length bounds:** 350–1 400 words (warn outside, truncate nothing).
8. **Persist** as a new `lesson` version (`READY`). Previous version → `SUPERSEDED` only after success.

### 4.4 Prefetching
After a lesson finishes and the generation gate is idle, the **next topic's lesson** is generated at background priority (cancelled immediately if any interactive request arrives). Setting: *Prefetch next lesson* (BALANCED on, LOW_MEMORY off). This hides latency without generating the whole curriculum.

## 5. Code explanations (FR-075–083)

### 5.1 Explanation types
| Target | Template | Default task | Context recipe (RAG §8.2) | Sections |
|---|---|---|---|---|
| **Method / function** | `explanation.symbol` | EXPLANATION (Advanced → EXPLANATION_DEEP) | Full body (P0), class header, callees/callers (EXACT/NAME_MATCH), retrieved | Purpose · How it works · Concepts · Watch out for |
| **Class / interface** | `explanation.symbol` (class variant) | EXPLANATION (Advanced → DEEP) | Class header + member signatures (P0), key member bodies by fan-in, implementations/subclasses (facts), injected deps | Purpose · Structure · How it's used · Concepts · Watch out for |
| **Interface / type** | `explanation.symbol` (type variant) | EXPLANATION | Declaration (P0), implementers/usages (facts + top 3 usage chunks) | Purpose · Shape · Who uses it · Concepts |
| **File** | `explanation.file` | EXPLANATION_DEEP | File outline (facts), top-level declarations, most central bodies, imports/dependents | Purpose · Structure · Connections · Concepts · Watch out for |
| **Code block (range)** | `explanation.range` | EXPLANATION (Advanced → DEEP) | Selected lines (P0, ≤ 400 lines), enclosing symbol header, referenced symbols | Purpose · How it works · Concepts · Watch out for |
| **Architectural concept** (e.g. "service layer", "how routing works here") | `explanation.concept` | EXPLANATION_DEEP | Module/layer graph facts, representative symbols per layer, routes, docs | What it is · How this project does it · Why this design · Watch out for |

"Related code" is rendered by the UI from deterministic relations (with confidence), never generated (FR-076).

### 5.2 Depth adaptation
Depth instruction text: PROMPT_DESIGN §4. Additionally:
| Depth | Length target | Walkthrough granularity | Concepts |
|---|---|---|---|
| Beginner | 250–500 words | Every meaningful line group | Define each, link to topics |
| Intermediate | 200–400 words | Logical steps | Name + one line |
| Advanced | 150–350 words | Key decisions only + edge cases | Only non-obvious concepts |

### 5.3 Caching
Key = `(targetKey, content_sha256 of target, depth, model, template@version, index_version_id)`. Hit → served instantly (`meta` + `done`). Stale (a key component changed) → served with a "may be outdated · Regenerate" hint.

## 6. Latency expectations on a 16 GB Mac [Estimate: measured in M2]
Output speed depends on the chip. Planning formula: `time ≈ load (0–15 s cold) + prompt_eval (context_tokens / pp_speed) + (thinking_tokens + answer_tokens) / tg_speed`.

| Artefact | Typical output tokens | qwen3:4b extra thinking | Planning target (warm) |
|---|---|---|---|
| Explanation (method) | 400–700 | +300–1 000 | first token ≤ 5 s (NFR-003, **at risk with always-on thinking**: the UI shows "Thinking…" from `message.thinking` arrival, so users see progress) · full ≤ 60 s |
| Lesson | 900–1 500 | +300–1 000 | first section ≤ 10 s, full ≤ 120 s |
| Path outline + 5 modules | 6 × 300–600 | +6 × 300–1 000 | ≤ 4 min total (background job with progress) |

If M2 shows qwen3:4b misses these targets because of thinking, the evidence-based response is to switch default `EXPLANATION`/`LESSON_GENERATION` to gemma3:4b or llama3.2:3b (no thinking) and keep qwen3:4b for chat. That decision is recorded in MODEL_ROUTING §4 and `docs/MODEL_EVALUATION.md`.
