# CodeMentor AI — Architecture

Status: draft v1.1 (Milestone 0), 2026-11-29. Implements the requirements in [`product/PRD.md`](product/PRD.md). Decisions marked **ADR** are recorded at the end.

## 1. System overview

```
┌──────────────────────────── User's laptop (everything local) ────────────────────────────┐
│                                                                                           │
│  Browser ──► Next.js frontend (:3000)                                                     │
│                │  REST + SSE (JSON)                                                       │
│                ▼                                                                          │
│  Spring Boot backend (:8080, binds 127.0.0.1) — modular monolith                         │
│   ┌──────────┬──────────┬──────────┬──────────┬──────────┬──────────┬──────────┐        │
│   │ project  │ analysis │ indexing │  search  │ learning │assessment│ progress │        │
│   └──────────┴──────────┴──────────┴──────────┴──────────┴──────────┴──────────┘        │
│   ┌────────────────────── shared: ai (LLM gateway) · jobs · storage · common ───┐        │
│        │ JDBC                         │ HTTP                    │ filesystem             │
│        ▼                              ▼                         ▼                         │
│  PostgreSQL 17 + pgvector       Ollama (:11434, host)      ~/.codementor/data            │
│  (Docker Compose)               qwen3 · qwen2.5 · gemma3    projects/{id}/source (RO)    │
│                                 llama3.2 · bge-m3                                         │
└───────────────────────────────────────────────────────────────────────────────────────────┘
         Only outbound call outside localhost: GitHub zipball download (user-initiated)
```

- **Frontend**: Next.js (App Router) with TypeScript, Tailwind, shadcn/ui, Monaco (read-only viewer), and React Flow (dependency graph). It talks only to the backend and never calls Ollama directly.
- **Backend**: a single Spring Boot application. Module boundaries are enforced with **Spring Modulith** (verified in tests) (ADR-1).
- **Database**: PostgreSQL with pgvector for relational data, full-text search, and vectors in one store (ADR-3).
- **Ollama** runs natively on the host so it can use Apple Silicon GPU/Metal. Docker Desktop on macOS can't pass the GPU through (ADR-4).
- **File storage**: imported sources live on disk, not in the database. The database holds metadata, symbols, chunks, and embeddings.

## 2. Backend modules

Package root: `com.codementor`. Each module exposes a small API (`*.api` package: services + DTOs + events). Its internals are package-private or in `internal` subpackages. Cross-module communication goes through the API or through Spring application events.

| Module | Responsibility | Depends on |
|---|---|---|
| `common` | Error model (RFC 9457 problem details), IDs, time, config properties | — |
| `storage` | Project workspace on disk, **PathGuard** (all file access goes through it), safe ZIP extraction | common |
| `jobs` | Background job registry: status, stage, progress, cancel, persisted in `job` table, SSE stream | common |
| `ai` | `LlmProvider` interface + Ollama implementation; task-based model routing; health checks; structured (JSON-schema) generation; streaming; embedding batches; prompt templates | common |
| `project` | Import (ZIP, GitHub), project CRUD, file tree, file content API, ignore rules, secret scanning | storage, jobs |
| `analysis` | Language detection, technology detection, `LanguageAnalyzer` SPI (Java, JS, TS), symbols, imports, dependency graph, entry points, overview facts | project (api), storage |
| `indexing` | Chunking, embedding pipeline, chunk/vector persistence | analysis (api), ai, jobs |
| `search` | Hybrid retrieval (FTS + vector + RRF), used by the UI and by the AI features | indexing (api), ai |
| `tutor` | Deep Dive explanations (with cache, FR-082), project chat, citation validation, Overview narrative | search, analysis (api), ai |
| `learning` | Concept catalogue (deterministic construct → concept rules, FR-052), learning paths (one active, others archived), modules, topics, lessons, anchor validation | analysis (api), search, ai |
| `assessment` | Quiz generation, validation, deterministic + rubric grading, disputes, pending evaluations, attempts | learning (api), search, ai |
| `progress` | Learning history, topic status, concept mastery, rule-based recommendations, dashboard (listens to learning/assessment events) | learning (api), assessment (api) |
| `settings` | Persisted app settings (Ollama URL, model routing, limits) | common |

Pipeline orchestration on import: `ProjectImported` event → analysis job → `ProjectAnalyzed` event → indexing job → `ProjectIndexed`. Each stage is a resumable job. Analysis results become usable before embeddings finish.

## 3. Data model (initial)

```
project(id, name, source_type[ZIP|GITHUB], source_ref, commit_sha, archive_sha256, status,
        root_path, size_bytes, file_count, created_at, analyzed_at, indexed_at, last_opened_at)
project_file(id, project_id, path, language, role, size_bytes, sha256, is_binary, is_ignored,
             ignore_reason, is_sensitive, sensitive_reason, line_count, diagnostic)
technology(id, project_id, name, category, version, evidence_path, evidence_line)
symbol(id, project_id, file_id, kind, name, qualified_name, parent_symbol_id,
       start_line, end_line, signature, modifiers jsonb, annotations jsonb, doc_comment)
file_dependency(project_id, from_file_id, to_file_id NULL, raw_import, kind, external_package)
entry_point(id, project_id, file_id, symbol_id NULL, kind, detail)
chunk(id, project_id, file_id, symbol_id NULL, start_line, end_line, language, content,
      content_tsv tsvector, embedding vector(1024) NULL, index_version)
job(id, project_id, type, status, stage, progress, message, error, created_at, updated_at)
app_setting(key, value jsonb)
learning_path(id, project_id, user_id, status[ACTIVE|ARCHIVED|GENERATING|FAILED], goal,
              level_profile jsonb, focus_paths jsonb, model, created_at)
learning_module(id, path_id, position, title, summary)
topic(id, module_id, position, title, description, objectives jsonb, difficulty, est_minutes,
      concepts jsonb, prerequisites jsonb, is_optional, is_general_concept)
topic_anchor(topic_id, file_id, symbol_id NULL, start_line, end_line, note)
lesson(id, topic_id, content_md, citations jsonb, model, generated_at)
quiz(id, topic_id, generated_at, model)
quiz_question(id, quiz_id, position, type, prompt, options jsonb, correct jsonb, rubric jsonb, anchors jsonb)
quiz_attempt(id, quiz_id, user_id, started_at, submitted_at, score)
quiz_answer(id, attempt_id, question_id, answer jsonb, score NULL, status[GRADED|PENDING],
            feedback, misconception, disputed, model)
topic_progress(topic_id, user_id, status[NOT_STARTED|IN_PROGRESS|COMPLETED|SKIPPED], updated_at)
learning_event(id, project_id, user_id, type, ref_id, payload jsonb, created_at)
explanation_cache(id, project_id, target_key, content_hash, depth, model, content_md,
                  citations jsonb, created_at)
chat_message(id, project_id, user_id, role, content, sources jsonb, created_at)
concept_mastery(project_id, user_id, concept, score, evidence_count, updated_at)
```

`user_id` is a constant local user in the MVP. The column exists so multi-user support doesn't need a migration of meaning. Schema is managed with Flyway. HNSW index on `chunk.embedding` (cosine), GIN index on `content_tsv`.

## 4. Code intelligence

### 4.1 Pipeline
1. **Inventory**: walk the project tree via PathGuard. Apply ignore rules. Detect binary files and language. Hash content. Run the secret scan.
2. **Technology detection**: parse manifests (Maven POM XML, Gradle via regex-level reading only, `package.json` JSON, `tsconfig.json`). Rules map dependencies to technologies (e.g. `spring-boot-starter-web` → Spring Web MVC, `next` → Next.js) and record evidence.
3. **Parsing**: through the `LanguageAnalyzer` SPI (`supports(language)`, `analyze(file, content) → FileAnalysis{symbols, imports, routes}`).
4. **Resolution**: resolve imports to project files: Java by package/class index, TS/JS by relative path, `tsconfig` `baseUrl`/`paths`, and index files.
5. **Graph & ranking**: file graph → directory/module graph. Centrality (in-degree + PageRank-lite) to rank key components.
6. **Overview facts**: a structured JSON document. It's the only input to the AI-written narrative.

### 4.2 Parsers (ADR-2)
- **Java → JavaParser** (pure Java, mature, full AST, Java 21 syntax). No native code, symbol solver not required for the MVP.
- **JavaScript / TypeScript / TSX → Tree-sitter** through the `io.github.bonede:tree-sitter` JNI bindings with the `tree-sitter-javascript` and `tree-sitter-typescript` grammars. This needs a spike in M4 to confirm native libraries load on macOS arm64 and linux/arm64+amd64 (Docker).
  - **Fallback if the spike fails**: a small bundled Node script using the TypeScript compiler API (`ts.createSourceFile`, parse only, no type-check), invoked via `ProcessBuilder` with a fixed argument list (no shell). It reads file paths from stdin and emits JSON. It only parses project files, never runs them.
- Parsers run with a per-file timeout and size cap. A parse failure records a diagnostic and falls back to line-window chunking. It never fails the whole job.

### 4.3 Chunking & retrieval
- Chunk unit = a symbol body (method/function/small class). Large symbols are split at statement boundaries with overlap. Non-code files (README, config) use heading/window chunks. Target ≤ 400 tokens per chunk.
- Each chunk's embedded text is prefixed with a header (`path`, enclosing class, symbol signature) to improve recall.
- **Retrieval** = top-k from FTS (`ts_rank`, identifiers split on camelCase/snake_case at index time) + top-k from vector cosine, fused by RRF. Then a cheap rerank: boost the same file or direct dependencies of the focus symbol. A token budget packer fills the LLM context.

## 5. AI layer

### 5.1 Provider & routing
- `LlmProvider` interface: `chat(request)`, `chatStream(request)`, `generateStructured(request, jsonSchema)`, `embed(texts)`, `listModels()`, `health()`. Only the `OllamaProvider` is implemented. It's a plain Spring `RestClient`/`WebClient` against Ollama's REST API (`/api/chat`, `/api/embed`, `/api/tags`, `/api/ps`) (ADR-5).
- `ModelRouter` resolves `TaskType → model + options` (temperature, num_ctx, keep_alive, think on/off for qwen3) from `app_setting`, with defaults from the spec.
- Concurrency: a semaphore around generation (default 1 concurrent generation, separate small pool for embeddings) to protect a 16 GB machine.
- Structured outputs use Ollama's `format` parameter with a JSON Schema. Responses are validated with a JSON Schema validator. On failure: one repair retry with the validation errors, then a clean error.

### 5.2 Grounding contract
1. Context sent to the model consists only of: retrieved chunks (with `path:start-end` headers), deterministic facts, and the user's question.
2. The prompt requires citations in the form `[path:start-end]` and forbids referring to code outside the context.
3. **Post-validation**: every cited path must exist in `project_file`, and the range must overlap a known chunk or be within the file's line count. Symbol names in generated learning anchors must match `symbol` rows. Failing references are stripped (explanations) or trigger regeneration (learning anchors, quiz anchors).
4. Low retrieval score → the model is told the context may be insufficient and must say so. The UI shows "limited evidence".

### 5.3 Prompt-injection stance
Imported code is untrusted text. It is always placed in clearly delimited data blocks, and the system prompt tells the model that content inside code blocks is data, not instructions. More importantly, **the LLM has no tools and no side effects**: its output is only displayed or validated against schemas, so an injected instruction can at worst produce a bad explanation, never an action.

## 6. Security

| Threat | Control |
|---|---|
| Zip slip / traversal | Normalise every entry name, reject `..`/absolute/drive-letter paths, verify `resolved.startsWith(projectRoot)` after `toRealPath` of the parent. Skip symlink entries. |
| Zip bombs | Limits on compressed size, total uncompressed bytes (counted while streaming, not trusting headers), entry count, per-entry ratio. Abort and clean up on breach. |
| Arbitrary file read via API | File API takes project ID + relative path. **PathGuard** resolves against the project root, rejects escapes, and refuses symlinks. Sensitive files return masked content. |
| Executing untrusted code | Nothing from a project is ever executed. No build tools, no package installs, no scripts. Manifests are parsed as data. The only subprocess is our own bundled parser (fallback), with fixed args and no shell. |
| Secrets reaching the LLM / index | Secret scan before indexing. Sensitive files excluded from chunks and embeddings. Pattern-matched secrets inside otherwise normal files are masked in chunk text. |
| SSRF via GitHub import | Only `github.com` URLs matching `^https://github\.com/[A-Za-z0-9-]{1,39}/[A-Za-z0-9._-]{1,100}(/tree/[^\s]+)?$`. The backend only calls `api.github.com` and follows redirects only to `codeload.github.com`. Size limits are applied while streaming. |
| SSRF via Ollama URL setting | Only `http(s)` schemes. Default and expected host is loopback. A non-loopback host shows a "data leaves this machine" warning (future-proofing the local-only guarantee). |
| Local network exposure | Backend binds `127.0.0.1`. CORS allows only the frontend origin. Spring Security: stateless, CSRF protection via a custom header requirement on mutating requests, and security headers. No auth in single-user MVP (documented assumption). |
| XSS from repo content / LLM output | Markdown rendered with sanitisation (no raw HTML). Code is shown in Monaco/escaped blocks. |
| Secrets in our own repo | No credentials committed. `.env` is git-ignored, `.env.example` is provided. |

## 7. Frontend structure

```
frontend/src/
  app/                      # routes
    page.tsx                # projects list / import
    settings/               # AI configuration & health
    projects/[id]/
      overview/  explorer/  search/  learn/  learn/[topicId]/  quiz/[quizId]/  progress/
  components/ui/            # shadcn/ui
  components/               # feature components (FileTree, CodeViewer, DeepDivePanel, JobProgress, ...)
  lib/api/                  # typed API client (generated types from backend OpenAPI)
  lib/hooks/                # TanStack Query hooks
```

- Data fetching: TanStack Query (caching, retries, loading/error states). SSE for job progress and streamed AI answers.
- API types are generated from the backend's OpenAPI spec (springdoc) so frontend and backend can't drift silently.

## 8. Deployment & dev environment

- **Dev**: `docker compose up -d db`, `./mvnw spring-boot:run`, `pnpm dev`, Ollama native.
- **Full stack**: `docker compose --profile app up` builds the backend and frontend images too. The backend reaches Ollama at `host.docker.internal:11434`.
- Data dir is configurable (`CODEMENTOR_DATA_DIR`, default `~/.codementor/data`) and mounted as a volume in Docker mode.

## 9. Architecture decision records

- **ADR-1 Modular monolith with Spring Modulith.** Gives enforced module boundaries (`ApplicationModules.verify()` in tests) and event-based decoupling without the operational cost of services. Any module can be extracted later if ever needed.
- **ADR-2 JavaParser for Java, Tree-sitter for JS/TS, behind a `LanguageAnalyzer` SPI.** JavaParser is the most reliable pure-Java option for Java. Tree-sitter gives fast, error-tolerant JS/TS parsing and a path to more languages. The official `jtreesitter` binding requires Java 22+ (FFM API), so we use the JNI binding on Java 21. The SPI makes the fallback (TS compiler API subprocess) a contained change.
- **ADR-3 PostgreSQL + pgvector for everything.** One datastore for relational data, FTS, and vectors. Simpler backup and fewer moving parts than a separate vector DB, and plenty for per-project indexes of up to ~10⁵ chunks.
- **ADR-4 Ollama on the host, not in Compose.** GPU acceleration on macOS needs native Ollama. Compose covers Postgres (and optionally the app).
- **ADR-5 Thin custom Ollama client instead of Spring AI.** We need precise control over `format` (JSON Schema), `think`, `keep_alive`, streaming, and model routing. A ~300-line client is easier to test (WireMock) and to keep stable than tracking a fast-moving framework. To be revisited if multiple providers are added.
- **ADR-6 Single local user, no login in the MVP.** Matches the local-first use case. Security relies on loopback binding and CORS. `user_id` columns keep multi-user possible.
- **ADR-7 Versions.** Use the latest stable Spring Boot, Next.js, and PostgreSQL/pgvector images at M1, pinned exactly (no floating tags). Java 21 LTS as required.
