# CodeMentor AI — Retrieval (RAG) & Context Assembly Specification

Version 1.0 · 2026-11-29 · Part of the [AI engine set](AI_PIPELINE.md) · Refines [REPOSITORY_PROCESSING.md](../architecture/REPOSITORY_PROCESSING.md) §7–8 and [AI_ARCHITECTURE.md](../architecture/AI_ARCHITECTURE.md) §7–8 · PRD FR-033–038, FR-076, FR-081

## 1. Principle
Retrieval supplies **evidence**. Deterministic analysis supplies **facts**. The model only *explains* evidence and facts. If something isn't in the evidence or facts, the model must say it couldn't find it. Retrieval quality is measured (AI_EVALUATION §4), not assumed.

## 2. Retrieval data model

All tables are project-scoped (`project_id`), owned as in BACKEND_ARCHITECTURE §4.2.

| Layer | Table(s) | Fields used by retrieval |
|---|---|---|
| Repository metadata | `project`, `technology`, `external_dependency`, `entry_point`, `route`, `module_node/edge` | name, languages, technologies (+ evidence), routes, entry points, module graph, layers |
| File metadata | `project_file` | path, language, role (source/test/config/docs), size, line count, flags (ignored, sensitive, binary, diagnostic), module key |
| Code symbols | `symbol` | kind, name, qualified name, signature, parent, line range, annotations, roles (e.g. `SPRING_SERVICE`, `REACT_COMPONENT`), exported, synthetic, doc comment |
| Structural relationships | `symbol_relation`, `file_dependency` | kind (EXTENDS, IMPLEMENTS, CALLS, INJECTS, INSTANTIATES, RENDERS, USES_HOOK, MAPS_ENTITY, REPOSITORY_FOR, PROVIDES_BEAN, HAS_FIELD_OF_TYPE, IMPORT), **confidence** (EXACT, NAME_MATCH, AMBIGUOUS, UNRESOLVED), source line |
| Source chunks | `chunk` | file, symbol, parent symbol, line range, kind, language, header, content (masked), token estimate, `tsv`, `embedding`, `embedding_dim`, index version |
| Embedding cache | `embedding_cache` | content hash + model → vector |

## 3. Chunking specification

### 3.1 Chunk units, in priority order
| Priority | Unit | Applies to | Rule |
|---|---|---|---|
| 1 | **Method / function / constructor** | Java, JS, TS | One chunk per body. Includes its annotations/decorators and doc comment |
| 2 | **Class / interface / enum / record header** | Java, JS, TS | Declaration line(s), annotations, fields, and member *signatures* (no bodies). Lets retrieval answer "what does this class contain?" |
| 3 | **Small type in full** | Classes/interfaces ≤ 400 tokens, TS types/interfaces, enums | Whole declaration as one chunk (no separate member chunks if the whole type fits) |
| 4 | **Type declarations** | TS `type`/`interface`, Java records | Whole declaration |
| 5 | **Documentation blocks** | Markdown files, large Javadoc/JSDoc blocks (> 10 lines) attached to modules/types | Markdown by heading section. Large doc comments become their own `DOC` chunk linked to the symbol |
| 6 | **Configuration structures** | `application.yml/properties`, `package.json`, `pom.xml`, `tsconfig.json`, Dockerfile, compose | Per top-level key/section (YAML/JSON), per `<dependency>`-group / `<build>` (XML), whole file if small. Secrets are masked first |
| 7 | **Module-level code** | JS/TS top-level statements (route registrations, exports, `app.listen`) outside functions | Grouped consecutive top-level statements, split at blank-line boundaries |
| 8 | **Fallback windows** | Files that failed parsing, unsupported text files | 60-line windows, 10-line overlap, split at blank lines where possible |

**Never** split by raw character count. Large symbols (> 400 tokens) split at **statement boundaries** (AST statement nodes) into ≤ 400-token parts with 3 lines of overlap. Each part keeps the method signature in its header.

### 3.2 Chunk metadata (stored)
| Field | Example |
|---|---|
| `project_id`, `file_id`, `index_version_id` | UUIDs |
| `path` (denormalised for display) | `src/main/java/com/acme/pet/PetService.java` |
| `language` | `java` |
| `kind` | `METHOD`, `CLASS_HEADER`, `TYPE`, `FUNCTION`, `COMPONENT`, `DOC`, `CONFIG`, `MODULE_CODE`, `WINDOW` |
| `symbol_id`, `symbol_name`, `symbol_kind` | `…`, `save`, `METHOD` |
| `parent_symbol_id`, `parent_name` | `…`, `PetService` |
| `start_line`, `end_line` | 31, 40 |
| `part` / `parts` | 1 / 1 |
| `related_symbol_ids` | Up to 10 direct relations (EXACT/NAME_MATCH) by priority: callees, callers, injected types, superclass, mapped entity. Denormalised for fast context expansion |
| `roles` | `SPRING_SERVICE`, `TRANSACTIONAL` |
| `header` | `File: …/PetService.java · class PetService (@Service) · method save(Pet pet): Pet · @Transactional` |
| `content` | Code text, secrets masked |
| `content_sha256`, `token_estimate`, `chunker_version` | Incremental indexing and budgeting |

### 3.3 Text used for each index
- **Embedding input** = `header` + `\n` + `content`. The header gives semantic context (file, class, role) that bare code lacks.
- **Keyword (FTS) document**, weighted:
  - `A`: symbol name + identifier-split form (`getPetById` → `get pet by id`) + parent name.
  - `B`: path segments + roles + annotations.
  - `C`: doc comment text.
  - `D`: content identifiers and string literals (identifier-split).

  Built with `setweight(to_tsvector('simple', …), 'A')` etc. The `simple` configuration (no stemming) is used for code tokens. An additional `english` vector is used for `DOC`/Markdown chunks so prose queries stem well.

## 4. Query processing

```mermaid
flowchart LR
    Q[user query / topic / target] --> N[normalise<br/>trim, lowercase copy,<br/>identifier split]
    N --> I{intent hints}
    I -->|looks like identifier<br/>e.g. PetService.save| S[symbol lookup<br/>exact / prefix on name & qualified_name]
    I -->|natural language| H[hybrid retrieval]
    S --> H
    H --> E[structural expansion]
    E --> F[filter & rerank]
    F --> P[evidence packing]
```
- **Identifier detection:** tokens with camelCase, `snake_case`, `.` qualification, or matching a known symbol name trigger exact symbol lookup. Exact hits enter the candidate pool with the highest prior.
- **Chat follow-ups:** a follow-up like "and what calls it?" is rewritten into a standalone query by `QUICK_TASK` using the last 2 turns (structured output `{ "query": "…", "symbols": ["…"] }`), validated (symbols must exist, else dropped). On rewrite failure, the raw message + last focus symbol name is used.

## 5. Hybrid retrieval

### 5.1 Candidate generation
| Retriever | Query | k | Notes |
|---|---|---|---|
| Keyword | `websearch_to_tsquery('simple', :q)` OR identifier-split variant. `ts_rank_cd(tsv, query, 32)` | 40 | Always available after analysis (FR-035) |
| Semantic | Query embedding (bge-m3, `/api/embed`) → `ORDER BY embedding::vector(1024) <=> :qv` with `WHERE embedding_dim = 1024 AND index_version_id = :active` | 40 | Uses the HNSW expression index. `SET LOCAL hnsw.ef_search = 80` |
| Symbol exact | Name / qualified name match | 10 | From §4 |

All candidate queries apply **mandatory filters**: `project_id = :p`, `index_version_id = :active`, file not sensitive, plus **user filters**: language, path prefix (`path LIKE :prefix || '%'` with escaped input), file role, symbol kind (FR-036).

HNSW index parameters: `m = 16`, `ef_construction = 64` (pgvector defaults). Re-evaluated in M5 with the retrieval suite.

### 5.2 Fusion
Reciprocal rank fusion: `score(c) = Σ_r w_r / (60 + rank_r(c))` with weights `w_keyword = 1.0`, `w_semantic = 1.0`, `w_symbol = 1.5`. Ties are broken by semantic similarity. Weights are tuned on the retrieval query set (AI_EVALUATION §4) and recorded.

### 5.3 Structural expansion (graph-aware retrieval)
After fusion, take the top 8 candidates and add **structural neighbours** that aren't already present:
- **For a focus symbol** (explanations): callers and callees (EXACT/NAME_MATCH only), injected dependencies, implemented interface / overriding method, mapped entity, the enclosing class header.
- **For a topic** (lessons/quizzes): the topic anchors' symbols plus one hop of EXACT relations.
- Neighbours enter with a score = 0.8 × parent score (callers/callees) or 0.6 × (other kinds), and carry `retrievedVia: "CALLS from PetController.create"` provenance.
- **AMBIGUOUS/UNRESOLVED relations never pull in evidence**. They're listed as facts with their confidence instead.

### 5.4 Filtering irrelevant context
1. **Score floor:** drop candidates below 25% of the top score (relative) unless they're structural neighbours of the focus.
2. **Deduplicate & merge:** overlapping ranges in the same file merge. A method chunk inside an included class chunk is dropped.
3. **Diversity:** at most 3 chunks per file in the first 10 (MMR-style penalty 0.85× per additional same-file chunk), unless the request focus is that file.
4. **Role penalty:** test files × 0.7 and generated/config × 0.8 unless the query mentions tests/config. Docs × 1.1 for conceptual queries ("what is", "why").
5. **Sensitive guard:** assert no chunk from a sensitive file (fail closed: drop and log).

### 5.5 Relevance signal
`evidenceStrength` ∈ {STRONG, MODERATE, WEAK, NONE}, from: top fused score (normalised), agreement (top-3 contain hits from both keyword and semantic), and presence of exact symbol hits. `WEAK`/`NONE` → `limitedEvidence = true` (FR-081). Thresholds are calibrated on the retrieval set.

## 6. Search API (user-facing, FR-036–037)
Same pipeline without structural expansion (unless filtering by symbol). Returns `SearchResult` with snippet (≤ 20 lines centred on the best-matching lines), highlights (keyword offsets), `matchType`, and score. If embeddings are incomplete, semantic candidates come only from embedded chunks, and the response reports `semanticCoverage`.

## 7. Feature flow exploration (future-compatible, Phase 2 feature)

Designed now so MVP data supports it later. **No call chain is ever invented.**

### 7.1 Flow model
```
Flow = ordered steps from an entry point, each step = (symbol, layer, relation-to-previous, confidence, evidence lines)
```
| Step layer | Detected from |
|---|---|
| API entry point | `route` (Spring mapping, Express route, Next.js route handler, NestJS decorator) |
| Controller / handler | Route's handler symbol |
| Service | Callee with `SPRING_SERVICE`/`@Injectable` role, or in a `service` module/layer |
| Repository | Callee with `SPRING_REPOSITORY` role / Spring Data interface / module in `repository` layer |
| Database entity | `REPOSITORY_FOR(E)` / `MAPS_ENTITY` relation / `@Entity` type used in signatures |
| Dependencies | Injected types, external dependency packages used on the path |

### 7.2 Tracing algorithm
1. Start at a route → handler (EXACT by construction).
2. Breadth-first over `CALLS` edges from the handler, max depth 6, preferring edges into "lower" layers (controller → service → repository → entity).
3. **Edge classification for display:**
   - **Verified**: EXACT relations (syntactic, unambiguous target).
   - **Inferred**: NAME_MATCH relations (receiver declared type, interface method), and framework conventions such as Spring Data method on a `REPOSITORY_FOR(E)` interface → entity E. Shown dashed with "inferred because …".
   - **Ambiguous**: shown as a branch "one of: A, B" and never followed automatically.
   - **Unknown**: path stops with "No further calls found in this project's code (may call external libraries or use dynamic dispatch)".
4. Interface calls stop at the interface method, listing "Implemented by: X (EXACT implements)". Following into an implementation is a user choice, labelled inferred.
5. The LLM may **narrate** a computed flow (`EXPLANATION_DEEP`), using the flow as facts and step bodies as evidence. It can't add steps. Steps it mentions are validated against the flow.

### 7.3 MVP readiness
The MVP already stores routes, relations with confidence, roles, and layers (REPOSITORY_PROCESSING §4–5). The Phase 2 work is the tracer, the flow UI, and the narration prompt. No schema change is expected.

## 8. Context assembly engine

`ContextAssembler.assemble(request) → AssembledContext`. Steps (mapping the 12-step brief):

| # | Step | Implementation |
|---|---|---|
| 1 | Identify the requested topic/target | Request type: `SYMBOL`, `FILE`, `RANGE`, `TOPIC`, `QUESTION`, `PATH_PLANNING`, `QUIZ`, `GRADING`. Resolve to IDs (symbol/file/topic). Validate existence + non-sensitive |
| 2 | Retrieve relevant symbols | Target symbol + parent + topic anchors' symbols + exact symbol hits from the query |
| 3 | Retrieve relevant code chunks | Target chunks (full body) + hybrid retrieval (§5) on a derived query (symbol name + signature + doc first sentence, or topic title + concepts, or user question) |
| 4 | Retrieve related files | Files of direct dependencies/dependents of the target file (file graph, EXACT imports), represented by their outline (facts) unless chunks were retrieved |
| 5 | Retrieve documentation | `DOC` chunks: README sections and doc comments retrieved by the same query (docs boost for conceptual requests) |
| 6 | Retrieve structural relationships | Relations of the focus symbol(s) with confidence → `facts.relations` (also returned to the UI as "Related code") |
| 7 | Filter irrelevant context | §5.4 |
| 8 | Apply context limits | Token budget per §8.1, priority packing per §8.2 |
| 9 | Assemble a structured prompt | PROMPT_DESIGN §2 layout: system → task → facts → evidence → user input |
| 10 | Generate content | `GenerationService` via ModelRouter |
| 11 | Validate source references | Citation/anchor/excerpt validation (AI_ARCHITECTURE §11) |
| 12 | Return structured output | Typed result: text + citations + evidence refs + relatedCode + limitedEvidence + model metadata |

### 8.1 Token budget
```
available  = num_ctx
reserved   = num_predict (+ thinking allowance if the model thinks)
system     = measured template tokens (≈ 350–600)
safety     = 8% of num_ctx
contextBudget = available − reserved − system − safety
```
Example, qwen3:4b explanation: `8192 − (1200 + 1024 thinking) − 500 − 655 ≈ 4 800 tokens` for facts + evidence + user input. This is why thinking-always-on matters (MODEL_ROUTING §1): it removes ~1k tokens of evidence space at 8k context.

Token counting: `estimate = chars / ratio(model, kind)`, starting at 3.2 chars/token for code and 4.0 for prose, calibrated by EMA from Ollama's `prompt_eval_count` on real requests (stored per model). A 3% margin is added on top of the estimate.

### 8.2 Priority packing (explanation of a symbol)
| Priority | Content | Share cap |
|---|---|---|
| P0 | Target code (full, or truncated with an explicit omission marker) | 40% |
| P1 | Facts: signature, annotations, roles, relations with confidence, file outline (compact) | 10% |
| P2 | Direct structural neighbours' code (callees first, then callers) | 25% |
| P3 | Retrieved related chunks by fused score | remaining |
| P4 | Documentation chunks | ≤ 10% |
| P5 | Conversation history (chat only, summarised beyond 6 turns) | ≤ 10% |

Unused shares cascade downwards. A chunk is included whole or not at all (no mid-chunk cuts), except the target (P0), which may be truncated at statement boundaries.

Recipes for other tasks (lesson, quiz, grading, path planning, narrative) are defined in [AI_ARCHITECTURE.md](../architecture/AI_ARCHITECTURE.md) §8.2 and detailed per task in LESSON_GENERATION and ASSESSMENT_ENGINE.

### 8.3 Assembled context object
```jsonc
{
  "requestType": "SYMBOL",
  "focus": {"symbolId": "…", "name": "PetService.save(Pet)", "fileId": "…", "lines": [31, 40]},
  "facts": {
    "symbol": {"signature": "public Pet save(Pet pet)", "annotations": ["@Transactional"], "roles": ["SPRING_SERVICE"]},
    "relations": [
      {"kind": "CALLED_BY", "target": "PetController.create(PetForm)", "confidence": "EXACT", "line": 52},
      {"kind": "CALLS", "target": "PetRepository.save", "confidence": "NAME_MATCH", "line": 36}
    ],
    "technologies": ["Spring Boot 3.3", "Spring Data JPA"]
  },
  "evidence": [
    {"id": "E1", "fileId": "…", "path": "…/PetService.java", "lines": [31, 40], "kind": "METHOD", "symbol": "PetService.save", "retrievedVia": "target", "text": "31 | @Transactional\n32 | public Pet save(Pet pet) {…"},
    {"id": "E2", "path": "…/PetController.java", "lines": [48, 60], "retrievedVia": "CALLED_BY (EXACT)", "text": "…"}
  ],
  "evidenceStrength": "STRONG",
  "limitedEvidence": false,
  "budget": {"numCtx": 8192, "contextTokens": 4730, "reserved": 2224}
}
```
The UI receives `evidence` (without text), `facts.relations` (as Related code), and `limitedEvidence` in the SSE `meta` event (AI_ARCHITECTURE §12).

## 9. Performance targets
| Operation | Target (reference machine) |
|---|---|
| Keyword retrieval (k=40) | ≤ 100 ms p95 |
| Query embedding (bge-m3, warm) | ≤ 300 ms [Estimate, measure M5] |
| Vector retrieval (HNSW, ≤ 100k chunks) | ≤ 100 ms p95 |
| Full assembly (retrieval + expansion + packing) | ≤ 800 ms p95 warm |
| Indexing throughput | Measured in M5 and reported. Budget: a 1 000-file project's embeddings in ≤ 10 min [Estimate] |
