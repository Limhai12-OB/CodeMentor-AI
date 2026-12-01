# CodeMentor AI — Database Design

Version 1.0 · 2026-11-29 · **Authoritative schema specification.** Supersedes the table summary in [BACKEND_ARCHITECTURE.md](../architecture/BACKEND_ARCHITECTURE.md) §4.2. Companions: [ENTITY_RELATIONSHIPS.md](ENTITY_RELATIONSHIPS.md) (ER diagrams, lifecycles, deletion matrix) · [INDEXING_STRATEGY.md](INDEXING_STRATEGY.md) (indexes, FTS, vector search, queries) · [API_CONTRACTS.md](../api/API_CONTRACTS.md)

## 1. Platform & verified facts
- **PostgreSQL 17** with **pgvector ≥ 0.8.0** (required for iterative HNSW index scans with filters, INDEXING_STRATEGY §4.3). Image `pgvector/pgvector:pg17`, pinned by digest at M1, with the pgvector version checked by a startup assertion (`SELECT extversion FROM pg_extension WHERE extname='vector'`).
- **Embedding dimension verified on the owner's machine (2026-11-29):** `POST /api/embed` with `bge-m3:latest` returned **1024-dimensional vectors**, **L2-normalised** (norm 1.0000). Cold load 1.28 s. The schema **doesn't hardcode** this: the dimension is probed at runtime and stored per index version (`index_version.embedding_dim`, `chunk_embedding.dim`), and vector indexes are created per dimension (§6.4).
- One schema (`public`). Migrations: Flyway (§9). Access: Spring Data JPA for aggregates, `JdbcClient` for bulk and vector/FTS queries.

## 2. Conventions
| Topic | Convention |
|---|---|
| Naming | `snake_case`, singular table names. FKs `<entity>_id`. Constraints `pk_`, `fk_<table>_<col>`, `uq_`, `ck_`. Indexes `ix_<table>_<cols>` |
| Primary keys | `id uuid` generated in the application as **UUIDv7** (time-ordered → good B-tree locality). Pure join tables use composite PKs |
| Timestamps | `timestamptz`, UTC. `created_at timestamptz not null default now()`. `updated_at` on mutable rows (set by the application) |
| Enumerations | `text` + `CHECK (col IN (…))`. Adding a value = a migration altering the check. Readable, no PG enum lock-in |
| Booleans | `not null default false` unless tri-state is meaningful |
| JSONB | Only for (a) **value objects always read with their parent and never queried by inner fields** (e.g. rubric, masked ranges), (b) **caches/snapshots** (profile snapshot, generation metadata), (c) small variable payloads (event payload). Never for data we join or filter on. Each JSONB column has a documented JSON Schema validated by the application |
| Arrays | `text[]` for small, ordered, non-relational lists (objectives, modifiers, roles). Never for references to other rows (join tables instead), except the documented denormalised retrieval cache `chunk.related_symbol_ids` |
| Lines | 1-based, inclusive. `CHECK (start_line >= 1 AND end_line >= start_line)` |
| Scoping | Every repository/learning table has `project_id` (direct or via parent) with `ON DELETE CASCADE` from `project` (ADR-13) |
| Users | `user_id uuid not null references app_user(id)`. The MVP has one seeded local user (ADR-6). Columns exist so multi-user doesn't need a semantic migration |
| Secrets | **No secrets are stored.** No API keys, no tokens (GitHub tokens are Phase 2 and go to the OS keychain, SECURITY_ARCHITECTURE §5.3). The Ollama URL is validated to contain no userinfo. File contents of sensitive files are never stored. Chunks store masked text |
| Text limits | Enforced by `CHECK (char_length(col) <= n)` where user- or model-supplied, to bound storage and rendering |

Column notation below: `NN` = not null, `D` = default, `FK→t (rule)` = foreign key with delete rule. Indexes are listed in INDEXING_STRATEGY.md.

---

## 3. Platform tables

### 3.1 `app_user`
**Purpose:** owner of learner data. One seeded row in the MVP.
| Column | Type | Notes |
|---|---|---|
| id | uuid PK | Seed: `00000000-0000-7000-8000-000000000001` |
| display_name | text NN D `'Local user'` | ≤ 80 |
| created_at | timestamptz NN | |
**Lifecycle/deletion:** created by migration, never deleted in the MVP. FKs from learner tables use `ON DELETE CASCADE` (a future "delete my data" feature).

### 3.2 `idempotency_key`
**Purpose:** dedupe retried POSTs that start jobs (API_CONTRACTS §2.7).
| Column | Type | Notes |
|---|---|---|
| key | text NN | ≤ 100, client-supplied `Idempotency-Key` |
| scope | text NN | Endpoint template, e.g. `POST /topics/{id}/quizzes` |
| request_hash | char(64) NN | SHA-256 of the canonical body + path params |
| response_status | smallint NN | |
| response_body | jsonb NN | Small (e.g. `JobRef`) |
| created_at / expires_at | timestamptz NN | `expires_at = created_at + 10 min` |
PK `(key, scope)`. **Lifecycle:** purged after expiry by a scheduled task. Same key + different hash → 422 `IDEMPOTENCY_KEY_REUSED`.

### 3.3 `job`, `job_event`
**Purpose:** persistent background job registry (BACKEND_ARCHITECTURE §6).

`job`
| Column | Type | Notes |
|---|---|---|
| id | uuid PK | |
| project_id | uuid FK→project (CASCADE) | Nullable for global jobs |
| type | text NN | ck: `IMPORT_PIPELINE, REANALYZE, REINDEX, GENERATE_PATH, GENERATE_LESSON_PREFETCH, GENERATE_QUIZ, GRADE_ATTEMPT` |
| status | text NN | ck: `QUEUED, RUNNING, CANCELLING, SUCCEEDED, FAILED, CANCELLED, INTERRUPTED` |
| stage | text | e.g. `EXTRACTING`, `ANALYZING`, `GENERATING` |
| progress | numeric(5,4) | ck 0..1. Null = indeterminate |
| counters | jsonb NN D `'{}'` | `filesTotal`, `filesDone`, `chunksTotal`, `chunksEmbedded`, … |
| stage_timings | jsonb NN D `'{}'` | stage → ms |
| message | text | ≤ 500 |
| error_code / error_detail | text | Stable code / user-safe detail ≤ 1000 |
| cancel_requested | boolean NN D false | |
| resume_state | jsonb | Stage checkpoint for resume |
| params | jsonb NN D `'{}'` | Handler input supplied at submission (added in Phase 1) |
| result_type / result_id | text / uuid | e.g. `LEARNING_PATH` |
| created_at, started_at, updated_at, finished_at | timestamptz | |

`job_event`: `id uuid PK`, `job_id FK→job (CASCADE) NN`, `level text NN ck (INFO, WARNING, ERROR)`, `stage text`, `message text NN ≤ 500`, `created_at`.

**Lifecycle:** state machine per BACKEND_ARCHITECTURE §6. At boot, `RUNNING` → `INTERRUPTED`. Finished jobs older than 30 days are pruned (keeping each project's latest 10). `job_event` follows its job.

### 3.4 `error_event`
`id uuid PK`, `code text NN`, `correlation_id text NN`, `source text NN` (endpoint or job type), `exception_class text`, `created_at`. Keeps the latest 500 rows (scheduled prune). No messages containing user content.

### 3.5 Spring Modulith `event_publication`
Created by Flyway from Spring Modulith's published JDBC schema (`V002`). Completed publications are pruned after 7 days.

---

## 4. Repository data

### 4.1 `project`
**Purpose:** root aggregate of an imported repository.
| Column | Type | Notes |
|---|---|---|
| id | uuid PK | Also the workspace folder name (`projects/{id}`) |
| name | text NN | 1..120 chars |
| status | text NN | ck: `IMPORTING, ANALYZING, INDEXING, READY, PARTIAL, FAILED` |
| source_type | text NN | ck: `ZIP, GITHUB` |
| source_url | text | Normalised `https://github.com/{owner}/{repo}` |
| source_ref | text | Branch/tag as requested |
| commit_sha | char(40) | ck `^[0-9a-f]{40}$` |
| archive_sha256 | char(64) NN | Duplicate detection (FR-020) |
| original_filename | text | ZIP only, ≤ 255 |
| size_bytes | bigint NN D 0 | Extracted size |
| disk_usage_bytes | bigint NN D 0 | Workspace + index estimate (NFR-073) |
| file_count, source_file_count, ignored_file_count, sensitive_file_count, binary_file_count, diagnostic_file_count | integer NN D 0 | Denormalised counters for lists/overview, recomputed at the end of each stage |
| focus_paths | text[] NN D `'{}'` | Optional focus directories (NFR-040) |
| analysis_version | text | Version set of analyzers used |
| active_index_version_id | uuid FK→index_version (SET NULL), DEFERRABLE INITIALLY DEFERRED | Atomic index swap (FR-039) |
| created_at, updated_at, analyzed_at, indexed_at, last_opened_at | timestamptz | |

Constraints: `ck_project_github_source`: `source_type <> 'GITHUB' OR (source_url IS NOT NULL AND commit_sha IS NOT NULL)`. No uniqueness on source (re-import creates a new project, FR-020).
**Lifecycle:** created by import (`IMPORTING`) → `ANALYZING` → `INDEXING` → `READY`. `PARTIAL` if indexing failed/cancelled after analysis. `FAILED` if extraction/scan/analysis failed (then deleted by cleanup, FR-018, unless the failure is at INDEXING). Source files are immutable after SCANNING.
**Deletion:** hard delete after typed confirmation (FR-019). Cascades to every project-scoped table. Afterwards the application (listener of `ProjectDeleted`, after commit) deletes the workspace directory and purges cache rows no longer referenced by any project (§4.12, §5.5), so NFR-033 holds.

### 4.2 `project_language`
**Purpose:** language breakdown (FR-022). `project_id FK→project (CASCADE)`, `language text NN`, `file_count int NN`, `loc int NN`. PK `(project_id, language)`. Replaced on re-analysis.

### 4.3 `project_file`
**Purpose:** inventory of every file **and directory** in the workspace. The DB allow-list for PathGuard (SECURITY_ARCHITECTURE §4).
| Column | Type | Notes |
|---|---|---|
| id | uuid PK | **Stable for the project's lifetime** (rows are updated, never re-created, on re-analysis) |
| project_id | uuid NN FK→project (CASCADE) | |
| kind | text NN | ck: `FILE, DIR` |
| path | text NN | Normalised relative path, ≤ 1024. ck: no leading `/`, no `..` segment, no `\` |
| parent_path | text NN | `''` for root-level entries |
| name | text NN | Last segment |
| extension | text | Lower-case, no dot |
| language | text | `java`, `javascript`, `typescript`, `markdown`, … |
| role | text | ck: `SOURCE, TEST, CONFIG, BUILD, DOCS, ASSET, OTHER` (null for DIR) |
| size_bytes | bigint NN D 0 | DIR: aggregate |
| child_count | integer | DIR only |
| line_count, loc | integer | FILE text only |
| sha256 | char(64) | Content hash (null for DIR) |
| encoding | text | Detected, e.g. `UTF-8` |
| is_binary | boolean NN D false | |
| ignore_reason | text | ck: `DEFAULT_RULE, GITIGNORE, TOO_LARGE, OUT_OF_FOCUS, BINARY`. Null = not ignored |
| is_ignored | boolean GENERATED ALWAYS AS (ignore_reason IS NOT NULL) STORED | |
| sensitive_reason | text | e.g. `FILENAME:.env`, `CONTENT:PRIVATE_KEY`. Null = not sensitive |
| is_sensitive | boolean GENERATED ALWAYS AS (sensitive_reason IS NOT NULL) STORED | |
| masked_ranges | jsonb NN D `'[]'` | `[{line, startCol, endCol, rule}]`. Value object. Never contains the secret |
| parse_status | text NN D `'NOT_APPLICABLE'` | ck: `PENDING, PARSED, PARTIAL, FAILED, TIMEOUT, SKIPPED, NOT_APPLICABLE` |
| analyzer_version | text | Analyzer version that produced the current facts |
| module_node_id | uuid FK→module_node (SET NULL) | |
| created_at, updated_at | timestamptz | |

Constraints: `uq_project_file_path (project_id, path)`. `ck_dir_fields`: `kind = 'FILE' OR (sha256 IS NULL AND role IS NULL)`.
**Lifecycle:** inserted during SCANNING. Analysis updates `parse_status`, `analyzer_version`, `module_node_id`. **Deletion:** only with the project.

### 4.4 `processing_diagnostic`
**Purpose:** processing errors/warnings per stage and file (parse errors, timeouts, skipped symlinks, encoding fallbacks, unresolved-import overflow). Replaces free-text diagnostics.
| Column | Type | Notes |
|---|---|---|
| id | uuid PK | |
| project_id | uuid NN FK→project (CASCADE) | |
| job_id | uuid FK→job (SET NULL) | |
| file_id | uuid FK→project_file (CASCADE) | Null for archive-level issues |
| stage | text NN | ck: `EXTRACTING, SCANNING, ANALYZING, INDEXING` |
| severity | text NN | ck: `INFO, WARNING, ERROR` |
| code | text NN | e.g. `PARSE_ERROR`, `PARSE_TIMEOUT`, `ENCODING_FALLBACK`, `SYMLINK_SKIPPED`, `NESTED_ARCHIVE`, `CHUNK_FALLBACK_WINDOW` |
| message | text NN | ≤ 500. **No file content** |
| line | integer | |
| created_at | timestamptz NN | |
**Lifecycle:** a stage deletes its previous diagnostics for the project before re-running (`DELETE … WHERE project_id=? AND stage=?`), so re-runs don't accumulate duplicates. `project.diagnostic_file_count` = distinct `file_id` with severity ≥ WARNING.

### 4.5 `technology`, `technology_evidence`
`technology`: `id uuid PK`, `project_id NN FK→project (CASCADE)`, `name text NN`, `category text NN ck (LANGUAGE, FRAMEWORK, BUILD, DATA, TESTING, TOOLING, RUNTIME)`, `version text`, `confidence text NN ck (HIGH, MEDIUM)`. `uq (project_id, name)`.
`technology_evidence`: `id uuid PK`, `technology_id NN FK→technology (CASCADE)`, `file_id NN FK→project_file (CASCADE)`, `line int`, `detail text ≤ 200` (e.g. `dependency spring-boot-starter-web`).
**Lifecycle:** replaced per analysis run (delete + insert in one transaction).

### 4.6 `external_dependency`
`id uuid PK`, `project_id NN FK→project (CASCADE)`, `ecosystem text NN ck (MAVEN, GRADLE, NPM)`, `name text NN`, `version text`, `scope text`, `manifest_file_id NN FK→project_file (CASCADE)`, `line int`. `uq (project_id, ecosystem, name, manifest_file_id)`. Replaced per analysis.

### 4.7 `symbol`
**Purpose:** extracted code symbols (FR-025–027).
| Column | Type | Notes |
|---|---|---|
| id | uuid PK | **Re-created on re-analysis** (references from learning data use `ON DELETE SET NULL` and keep file + lines) |
| project_id | uuid NN FK→project (CASCADE) | |
| file_id | uuid NN FK→project_file (CASCADE) | |
| parent_id | uuid FK→symbol (CASCADE) | Enclosing symbol |
| kind | text NN | ck: `PACKAGE, CLASS, INTERFACE, ENUM, RECORD, ANNOTATION_TYPE, METHOD, CONSTRUCTOR, FIELD, ENUM_CONSTANT, FUNCTION, TYPE_ALIAS, COMPONENT, VARIABLE, MODULE` |
| name | text NN | ≤ 255 |
| qualified_name | text NN | ≤ 1024 (e.g. `com.acme.pet.PetService#save(Pet)`, `src/lib/db.ts#getUser`) |
| signature | text | ≤ 1000 |
| start_line, end_line | integer NN | ck as §2 |
| modifiers | text[] NN D `'{}'` | |
| annotations | jsonb NN D `'[]'` | `[{name, values}]`. Value objects (queried via `roles` instead) |
| roles | text[] NN D `'{}'` | `SPRING_SERVICE`, `SPRING_REPOSITORY`, `REST_CONTROLLER`, `ENTITY`, `REACT_COMPONENT`, `TRANSACTIONAL`, `NEXT_ROUTE`, … (queried, GIN-indexed) |
| doc | text | ≤ 4000 |
| exported | boolean NN D false | JS/TS |
| synthetic | boolean NN D false | e.g. Lombok-generated accessors |
| loc, param_count, complexity | integer | Indicators (FR-046) |
**Lifecycle:** per-file delete-and-insert inside the analysis transaction for that file. Cross-file resolution then rebuilds relations.

### 4.8 `symbol_relation`, `symbol_relation_candidate`
**Purpose:** structural relationships with confidence (REPOSITORY_PROCESSING §5).

`symbol_relation`
| Column | Type | Notes |
|---|---|---|
| id | uuid PK | |
| project_id | uuid NN FK→project (CASCADE) | |
| from_symbol_id | uuid NN FK→symbol (CASCADE) | |
| kind | text NN | ck: `EXTENDS, IMPLEMENTS, CALLS, INJECTS, INSTANTIATES, RENDERS, USES_HOOK, MAPS_ENTITY, REPOSITORY_FOR, PROVIDES_BEAN, HAS_FIELD_OF_TYPE, RETURNS, ANNOTATED_WITH` |
| confidence | text NN | ck: `EXACT, NAME_MATCH, AMBIGUOUS, UNRESOLVED` |
| to_symbol_id | uuid FK→symbol (CASCADE) | Set for EXACT/NAME_MATCH |
| to_external | text | ≤ 300, e.g. `org.springframework.data.jpa.repository.JpaRepository` |
| source_file_id | uuid NN FK→project_file (CASCADE) | |
| source_line | integer | |
Constraint `ck_relation_target`:
`(confidence IN ('EXACT','NAME_MATCH') AND to_symbol_id IS NOT NULL) OR (confidence = 'AMBIGUOUS' AND to_symbol_id IS NULL) OR (confidence = 'UNRESOLVED' AND to_symbol_id IS NULL)`.

`symbol_relation_candidate`: `relation_id FK→symbol_relation (CASCADE)`, `symbol_id FK→symbol (CASCADE)`. PK both. Only for AMBIGUOUS (2..10 rows).
**Lifecycle:** rebuilt in full on each (re-)analysis (REPOSITORY_PROCESSING §10).

### 4.9 `file_dependency`
`id uuid PK`, `project_id NN FK→project (CASCADE)`, `from_file_id NN FK→project_file (CASCADE)`, `to_file_id FK→project_file (CASCADE)`, `raw_specifier text NN ≤ 500`, `kind text NN ck (IMPORT, STATIC_IMPORT, REEXPORT, DYNAMIC_IMPORT, SIDE_EFFECT, REQUIRE)`, `resolution text NN ck (RESOLVED, EXTERNAL, UNRESOLVED)`, `external_package text`, `line int`. ck: `resolution <> 'RESOLVED' OR to_file_id IS NOT NULL`. Rebuilt per analysis.

### 4.10 `route`, `entry_point`
`route`: `id`, `project_id NN FK (CASCADE)`, `framework text NN ck (SPRING_MVC, EXPRESS, NEXT_APP, NEXT_PAGES, NESTJS)`, `http_method text` (null = any), `path text NN ≤ 500` (`<dynamic>` allowed), `handler_symbol_id FK→symbol (SET NULL)`, `file_id NN FK→project_file (CASCADE)`, `line int`.
`entry_point`: `id`, `project_id NN FK (CASCADE)`, `kind text NN ck (MAIN_METHOD, SPRING_BOOT_APP, PACKAGE_JSON_MAIN, PACKAGE_JSON_BIN, PACKAGE_JSON_SCRIPT, NEXT_ROUTE, SERVER_BOOTSTRAP, NEST_BOOTSTRAP)`, `file_id NN FK→project_file (CASCADE)`, `symbol_id FK→symbol (SET NULL)`, `detail jsonb NN D '{}'` (e.g. script name and command, as data). Both rebuilt per analysis.

### 4.11 `module_node`, `module_edge`
`module_node`: `id`, `project_id NN FK (CASCADE)`, `module_key text NN` (e.g. `com.acme.pet.service`, `src/components`), `label text NN`, `layer text NN ck (CONTROLLER, SERVICE, REPOSITORY, ENTITY, PAGE, COMPONENT, HOOK, LIB, API, CONFIG, TEST, OTHER)`, `file_count int`, `loc int`, `fan_in int`, `fan_out int`, `centrality real`. `uq (project_id, module_key)`.
`module_edge`: `from_module_id FK→module_node (CASCADE)`, `to_module_id FK→module_node (CASCADE)`, `project_id NN FK (CASCADE)`, `weight int NN`. PK `(from_module_id, to_module_id)`. Rebuilt per analysis (files' `module_node_id` reassigned in the same transaction).

### 4.12 `file_analysis_cache` (incremental analysis)
**Purpose:** content-addressed per-file analyzer output, reused across re-analysis and duplicate imports (ADR-12).
| Column | Type | Notes |
|---|---|---|
| content_sha256 | char(64) NN | |
| language | text NN | |
| analyzer_version | text NN | |
| result | jsonb NN | Serialized `FileAnalysis` (TOAST-compressed) |
| byte_size | integer NN | For cache size cap |
| created_at, last_used_at | timestamptz NN | |
PK `(content_sha256, language, analyzer_version)`. **Not project-scoped**, so deleting a project triggers `DELETE FROM file_analysis_cache c WHERE NOT EXISTS (SELECT 1 FROM project_file f WHERE f.sha256 = c.content_sha256)` (NFR-033). Size cap (default 500 MB) with LRU eviction by `last_used_at`. Sensitive files are never analyzed, so never cached.

---

## 5. Indexing & retrieval data

### 5.1 `index_version`
**Purpose:** one build of a project's search index (atomic swap, model changes).
| Column | Type | Notes |
|---|---|---|
| id | uuid PK | |
| project_id | uuid NN FK→project (CASCADE) | |
| status | text NN | ck: `BUILDING, READY, STALE, FAILED, SUPERSEDED` |
| embedding_model | text NN | e.g. `bge-m3:latest` |
| embedding_model_digest | text | From `/api/tags`. Detects a re-pulled model with changed weights |
| embedding_dim | integer NN | ck 1..4096. **From the runtime probe**, never assumed |
| chunker_version | text NN | |
| analysis_version | text NN | |
| chunk_count, embedded_count | integer NN D 0 | |
| error_code | text | |
| created_at, completed_at | timestamptz | |
Constraints: partial unique `(project_id) WHERE status = 'BUILDING'` (one build at a time).
**Implemented (V040):** `embedding_model` and `embedding_dim` are nullable until embedding starts (the probe result is written then), so chunks and keyword search exist before Ollama is reachable; `ck_index_version_ready_model` requires both for `READY`/`STALE`. Search reads the active version, else the newest `BUILDING` version with chunks (keyword-first availability; semantic results only from its embedded chunks).
**Lifecycle:** `BUILDING → READY` (becomes `project.active_index_version_id` in the same transaction, and the previous version → `SUPERSEDED`). `READY → STALE` when the embedding model changes (still searchable with its own model). `BUILDING → FAILED`. **Deletion:** `SUPERSEDED`/`FAILED` versions are deleted asynchronously after the swap (cascades to chunks and embeddings).

### 5.2 `file_index_state`
**Purpose:** per-file indexing status within a version (incremental indexing, resume).
`index_version_id FK→index_version (CASCADE)`, `file_id FK→project_file (CASCADE)`, `content_sha256 char(64) NN`, `status text NN ck (PENDING, CHUNKED, EMBEDDED, SKIPPED, FAILED)`, `chunk_count int NN D 0`, `updated_at`. PK `(index_version_id, file_id)`.

### 5.3 `chunk`
**Purpose:** retrieval unit (RAG_SPECIFICATION §3).
| Column | Type | Notes |
|---|---|---|
| id | uuid PK | |
| project_id | uuid NN FK→project (CASCADE) | |
| index_version_id | uuid NN FK→index_version (CASCADE) | |
| file_id | uuid NN FK→project_file (CASCADE) | |
| symbol_id | uuid FK→symbol (SET NULL) | |
| parent_symbol_id | uuid FK→symbol (SET NULL) | |
| kind | text NN | ck: `METHOD, CLASS_HEADER, TYPE, FUNCTION, COMPONENT, DOC, CONFIG, MODULE_CODE, WINDOW` |
| language | text NN | |
| start_line, end_line | integer NN | ck as §2 |
| part, parts | smallint NN D 1 | Split large symbols |
| header | text NN | ≤ 600 |
| content | text NN | **Masked** code/prose. ≤ 16 000 chars |
| content_sha256 | char(64) NN | Of `header + content`. Embedding cache key |
| token_estimate | integer NN | |
| roles | text[] NN D `'{}'` | Copied from symbol for filtering/boosting |
| related_symbol_ids | uuid[] NN D `'{}'` | **Denormalised retrieval cache** (≤ 10). Not FK-enforced. Ignored if stale (resolved through `symbol`) |
| search_a, search_b, search_c, search_d | text | Prepared FTS fields (identifier-split by the app, RAG §3.3) |
| tsv | tsvector GENERATED ALWAYS AS (setweight(to_tsvector('simple', coalesce(search_a,'')),'A') ‖ setweight(to_tsvector('simple', coalesce(search_b,'')),'B') ‖ setweight(to_tsvector('simple', coalesce(search_c,'')),'C') ‖ setweight(to_tsvector('simple', coalesce(search_d,'')),'D')) STORED | |
| tsv_en | tsvector GENERATED ALWAYS AS (CASE WHEN kind = 'DOC' THEN to_tsvector('english', coalesce(search_c,'') ‖ ' ' ‖ content) END) STORED | Stemmed prose search |
| created_at | timestamptz NN | |
(`‖` in the table stands for SQL string/tsvector concatenation `||`, escaped for Markdown.)

**Lifecycle:** inserted with the version (`BUILDING`). Immutable afterwards. Deleted with its version.

### 5.4 `chunk_embedding`
**Purpose:** vector per chunk, separate from `chunk` so chunks (and keyword search) exist before embeddings and wide-row updates are avoided.
| Column | Type | Notes |
|---|---|---|
| chunk_id | uuid PK FK→chunk (CASCADE) | |
| project_id | uuid NN | Denormalised for filtered vector search (FK→project CASCADE) |
| index_version_id | uuid NN FK→index_version (CASCADE) | Denormalised |
| model | text NN | |
| dim | integer NN | Equals `index_version.embedding_dim` |
| embedding | vector NN | **Untyped** column. `CHECK (vector_dims(embedding) = dim)` |
| created_at | timestamptz NN | |
**Lifecycle:** inserted during the embedding stage (resumable: chunks without a row are pending). Deleted with chunk/version.

### 5.5 `embedding_cache`
`content_sha256 char(64)`, `model text`, `model_digest text`, `dim integer NN`, `embedding vector NN CHECK (vector_dims(embedding) = dim)`, `created_at`, `last_used_at`. PK `(content_sha256, model)`. Not project-scoped, so it's purged on project deletion when no remaining `chunk.content_sha256` references it (NFR-033). Size cap with LRU. Entries whose `model_digest` differs from the current model digest are ignored and lazily replaced.

### 5.6 `vector_index_registry`
**Purpose:** track HNSW indexes created per embedding dimension (managed DDL, INDEXING_STRATEGY §4.2).
`dim integer PK ck 1..4096`, `index_name text NN unique`, `opclass text NN D 'vector_cosine_ops'`, `created_at`. Seeded by migration with `1024`, the verified bge-m3 dimension. An index for another dimension is created only when a probe reports it.

---

## 6. Explanation & tutor data

### 6.1 `explanation`
**Purpose:** cache of generated explanations and overview narratives (FR-082, FR-048). Regenerable, so JSONB is used for citation/evidence snapshots.
| Column | Type | Notes |
|---|---|---|
| id | uuid PK | |
| project_id | uuid NN FK→project (CASCADE) | |
| kind | text NN | ck: `EXPLANATION, NARRATIVE` |
| target_type | text NN | ck: `FILE, SYMBOL, RANGE, CONCEPT, PROJECT` |
| target_key | text NN | Canonical key, e.g. `symbol:com.acme…#save(Pet)` / `range:{fileId}:31-40` |
| file_id | uuid FK→project_file (CASCADE) | |
| symbol_id | uuid FK→symbol (SET NULL) | |
| start_line, end_line | integer | |
| depth | text NN | ck: `BEGINNER, INTERMEDIATE, ADVANCED` |
| content_sha256 | char(64) NN | Of the target content at generation time |
| index_version_id | uuid FK→index_version (SET NULL) | |
| model, prompt_template | text NN | |
| prompt_version | integer NN | |
| body_md | text NN | ≤ 30 000. Citations as canonical markers |
| citations, evidence, related | jsonb NN | Snapshots for rendering |
| limited_evidence, stopped, fallback_used | boolean NN D false | |
| created_at, last_served_at | timestamptz NN | `last_served_at` drives the 90-day prune |
Unique: `(project_id, target_key, content_sha256, depth, model, prompt_version)` (a regeneration replaces the row via upsert, so there are no duplicate cache rows). **Lifecycle:** upserted on generation. Shown as stale when any key part mismatches. Pruned after 90 days without being served.

### 6.2 `chat_message`
`id uuid PK`, `project_id NN FK (CASCADE)`, `user_id NN FK→app_user (CASCADE)`, `role text NN ck (USER, ASSISTANT)`, `content text NN ≤ 30 000`, `citations jsonb NN D '[]'`, `evidence jsonb NN D '[]'`, `limited_evidence boolean NN D false`, `model text`, `outcome text ck (OK, STOPPED, FAILED)`, `created_at`. **Lifecycle:** append-only. "Clear conversation" deletes the project's rows (confirmed).

---

## 7. Learning data

### 7.1 `learner_profile`, `learner_familiarity`
`learner_profile`: `project_id FK→project (CASCADE)`, `user_id FK→app_user (CASCADE)`, `level text NN ck (BEGINNER, INTERMEDIATE, ADVANCED)`, `goal text ≤ 300`, `focus_paths text[] NN D '{}'`, `created_at`, `updated_at`. PK `(project_id, user_id)`.
`learner_familiarity`: `project_id`, `user_id`, `technology_name text NN`, `rating text NN ck (NONE, BASIC, COMFORTABLE)`. PK `(project_id, user_id, technology_name)`. FK `(project_id, user_id) → learner_profile (CASCADE)`.
**Lifecycle:** upserted by onboarding (`PUT`). One row per learner per project.

### 7.2 `concept_candidate`, `concept_candidate_anchor`
`concept_candidate`: `id`, `project_id NN FK (CASCADE)`, `concept_key text NN` (catalogue key, e.g. `spring.tx`), `label text NN`, `rule_id text NN`, `catalogue_version text NN`, `difficulty_prior text NN ck (BEGINNER, INTERMEDIATE, ADVANCED)`, `weight real NN`. `uq (project_id, concept_key)`.
`concept_candidate_anchor`: `id`, `candidate_id NN FK→concept_candidate (CASCADE)`, `file_id NN FK→project_file (CASCADE)`, `symbol_id FK→symbol (SET NULL)`, `start_line`, `end_line`, `rank smallint NN`, `llm_ref text NN` (`A1…`, unique per project at generation time).
**Lifecycle:** rebuilt after each analysis (deterministic). Topics copy anchors into `topic_anchor`, so path data doesn't depend on candidate rows.

### 7.3 `learning_path`
| Column | Type | Notes |
|---|---|---|
| id | uuid PK | |
| project_id | uuid NN FK→project (CASCADE) | |
| user_id | uuid NN FK→app_user (CASCADE) | |
| status | text NN | ck: `GENERATING, ACTIVE, ARCHIVED, FAILED` |
| goal | text | ≤ 300 |
| profile_snapshot | jsonb NN | Profile + familiarity at generation (reproducibility) |
| model, prompt_version | text / integer | |
| generation_job_id | uuid FK→job (SET NULL) | |
| created_at, activated_at, archived_at | timestamptz | |
Constraint: partial unique `(project_id, user_id) WHERE status = 'ACTIVE'` (FR-061).
**Lifecycle:** `GENERATING → ACTIVE` (the previous `ACTIVE` → `ARCHIVED` in the same transaction). `GENERATING → FAILED` (row deleted by cleanup after 24 h). **Deletion:** with the project only. Archived paths are kept (read-only) with their progress.

### 7.4 `learning_module`
`id`, `path_id NN FK→learning_path (CASCADE)`, `position smallint NN`, `title text NN ≤ 80`, `summary text ≤ 300`. `uq (path_id, position) DEFERRABLE INITIALLY DEFERRED` (reordering).

### 7.5 `topic`
| Column | Type | Notes |
|---|---|---|
| id | uuid PK | |
| module_id | uuid NN FK→learning_module (CASCADE) | |
| path_id | uuid NN FK→learning_path (CASCADE) | Denormalised for path-wide queries |
| position | smallint NN | Within the module |
| title | text NN | ≤ 120 |
| description | text | ≤ 300 |
| objectives | text[] NN | 2–4 items, ck `cardinality(objectives) BETWEEN 1 AND 6` |
| difficulty | text NN | ck: `BEGINNER, INTERMEDIATE, ADVANCED` |
| est_minutes | smallint NN | ck 5..40 |
| primary_concept_key | text NN | |
| optional | boolean NN D false | FR-057 |
| general_concept | boolean NN D false | FR-055 |
| created_at | timestamptz NN | |
`uq (module_id, position) DEFERRABLE INITIALLY DEFERRED`.

### 7.6 `topic_concept`, `topic_prerequisite`, `topic_anchor`
- `topic_concept`: `topic_id FK→topic (CASCADE)`, `concept_key text`. PK both.
- `topic_prerequisite`: `topic_id FK→topic (CASCADE)`, `prerequisite_topic_id FK→topic (CASCADE)`. PK both. `ck (topic_id <> prerequisite_topic_id)`. Same-path and acyclicity are enforced by the generator (FR-056) and verified by a deferred constraint trigger `trg_topic_prereq_same_path` (cheap check of `path_id` equality).
- `topic_anchor`: `id`, `topic_id NN FK→topic (CASCADE)`, `position smallint NN`, `file_id NN FK→project_file (CASCADE)`, `symbol_id FK→symbol (SET NULL)`, `symbol_qualified_name text` (kept for re-linking after re-analysis), `start_line`, `end_line`, `note text ≤ 200`.

### 7.7 `lesson`
| Column | Type | Notes |
|---|---|---|
| id | uuid PK | |
| topic_id | uuid NN FK→topic (CASCADE) | |
| version | integer NN | 1, 2, … |
| status | text NN | ck: `GENERATING, READY, FAILED, SUPERSEDED` |
| depth | text NN | ck: `BEGINNER, INTERMEDIATE, ADVANCED` |
| body_md | text | ≤ 40 000. Excerpts as placeholders resolved at render time |
| sections | jsonb | Parsed sections: `{concept, whyItExists, implementation, walkthrough, analogy, commonMistakes, summary, knowledgeChecks:[{q,a}]}` (value object for rendering) |
| model, prompt_template | text | |
| prompt_version | integer | |
| index_version_id | uuid FK→index_version (SET NULL) | |
| word_count | integer | |
| created_at, completed_at | timestamptz | |
Constraints: `uq (topic_id, version)`. Partial unique `(topic_id) WHERE status = 'READY'` (one current lesson).
**Lifecycle:** new version `GENERATING` → `READY` (the previous `READY` → `SUPERSEDED` in the same transaction, FR-060) or → `FAILED`. Superseded versions keep the last 3, older ones are pruned.

### 7.8 `lesson_reference`
**Purpose:** normalised source references of a lesson (citations, excerpts, anchors used). Supports "where is this file taught?" and re-validation after re-analysis.
`id`, `lesson_id NN FK→lesson (CASCADE)`, `kind text NN ck (CITATION, EXCERPT, ANCHOR)`, `position smallint NN`, `evidence_label text` (`E3`), `file_id NN FK→project_file (CASCADE)`, `symbol_id FK→symbol (SET NULL)`, `start_line int NN`, `end_line int NN`. Written once with the lesson version.

---

## 8. Assessment & progress data

### 8.1 `quiz`
`id`, `project_id NN FK (CASCADE)`, `topic_id FK→topic (CASCADE)` (null for weak-area quizzes), `kind text NN ck (TOPIC, WEAK_AREAS)`, `status text NN ck (GENERATING, READY, FAILED)`, `question_count smallint`, `generator_model text`, `verifier_model text`, `prompt_version int`, `generation_job_id FK→job (SET NULL)`, `created_at`. ck: `kind <> 'TOPIC' OR topic_id IS NOT NULL`.

### 8.2 `quiz_question`
| Column | Type | Notes |
|---|---|---|
| id | uuid PK | |
| quiz_id | uuid NN FK→quiz (CASCADE) | |
| position | smallint NN | `uq (quiz_id, position)` |
| type | text NN | ck: `MCQ, TRUE_FALSE, CODE_READING, EXPLANATION, SHORT_ANSWER, DEBUGGING` |
| difficulty | text NN | ck levels |
| prompt | text NN | ≤ 1000 |
| options | text[] | Exactly 4 for MCQ-like (ck `options IS NULL OR cardinality(options) = 4`) |
| expected_answer | jsonb NN | `{correctIndex}` / `{boolean}` / `{accepted:[…]}` / `{modelAnswer}`. **Never exposed before submission** |
| rubric | jsonb | `[{id, criterion, weight, critical}]`. Free-text types |
| hint | text | ≤ 200 (FR-102) |
| explanation | text NN | ≤ 1500 |
| excerpt_file_id | uuid FK→project_file (CASCADE) | |
| excerpt_start_line, excerpt_end_line | integer | |
| mutation | jsonb | DEBUGGING: `{operator, line, before, after}` |
| verification | jsonb | Verifier result snapshot |
| created_at | timestamptz NN | |

### 8.3 `quiz_question_concept`, `quiz_question_reference`
- `quiz_question_concept`: `question_id FK (CASCADE)`, `concept_key text`. PK both. Used for mastery.
- `quiz_question_reference`: `id`, `question_id NN FK (CASCADE)`, `file_id NN FK→project_file (CASCADE)`, `symbol_id FK→symbol (SET NULL)`, `start_line`, `end_line`.

### 8.4 `quiz_attempt`
`id`, `quiz_id NN FK→quiz (CASCADE)`, `user_id NN FK→app_user (CASCADE)`, `status text NN ck (IN_PROGRESS, GRADING, GRADED, PARTIALLY_PENDING)`, `objective_correct smallint`, `objective_total smallint`, `score numeric(4,3)` (0..1, over graded answers), `started_at NN`, `submitted_at`, `graded_at`, `grading_job_id FK→job (SET NULL)`. Retaking the same quiz creates a new attempt (history is intended, not duplication).

### 8.5 `quiz_answer`
| Column | Type | Notes |
|---|---|---|
| id | uuid PK | |
| attempt_id | uuid NN FK→quiz_attempt (CASCADE) | |
| question_id | uuid NN FK→quiz_question (CASCADE) | `uq (attempt_id, question_id)`. Answers are **upserted** while in progress (no duplicates) |
| answer | jsonb | `{selectedIndex}` / `{boolean}` / `{text}` (text ≤ 4000) |
| hint_used | boolean NN D false | |
| status | text NN | ck: `UNANSWERED, GRADED, PENDING` |
| score | numeric(2,1) | ck `score IN (0, 0.5, 1)` |
| confidence | text | ck: `HIGH, MEDIUM, LOW` |
| final_evaluation_id | uuid FK→answer_evaluation (SET NULL), DEFERRABLE INITIALLY DEFERRED | |
| disputed | boolean NN D false | |
| dispute_reason | text | ≤ 500 |
| disputed_at, updated_at | timestamptz | |

### 8.6 `answer_evaluation`
**Purpose:** each grading run (deterministic, LLM, second opinion), for transparency and consistency analysis.
| Column | Type | Notes |
|---|---|---|
| id | uuid PK | |
| answer_id | uuid NN FK→quiz_answer (CASCADE) | |
| grader_type | text NN | ck: `DETERMINISTIC, LLM` |
| model, prompt_version, seed | text / int / int | LLM only |
| is_second_opinion | boolean NN D false | |
| outcome | text NN | ck: `OK, INVALID_OUTPUT, TIMEOUT, UNAVAILABLE` |
| criteria | jsonb | `[{id, judgement, reason, quote}]` |
| raw_score | numeric(4,3) | |
| discrete_score | numeric(2,1) | ck in (0, 0.5, 1) |
| feedback | jsonb | `{didWell, improve, keyIdea, evidence[]}` |
| misconception | text | ≤ 240 |
| created_at | timestamptz NN | |

### 8.7 `learning_session`
**Purpose:** groups activity into study sessions (history, dashboard "recent activity"). Updated in place, never duplicated.
| Column | Type | Notes |
|---|---|---|
| id | uuid PK | |
| user_id | uuid NN FK→app_user (CASCADE) | |
| project_id | uuid NN FK→project (CASCADE) | |
| started_at, last_activity_at | timestamptz NN | |
| ended_at | timestamptz | Null = open |
| active_seconds | integer NN D 0 | Sum of gaps ≤ 5 min between events (longer gaps add nothing; implemented in V080, see BACKEND_ARCHITECTURE §6.1) |
| event_count | integer NN D 0 | |
Constraint: partial unique `(user_id, project_id) WHERE ended_at IS NULL` (one open session).
**Rule (single statement, no duplicates):** on each learning event, `UPDATE … SET last_activity_at = now(), event_count = event_count + 1, active_seconds = active_seconds + LEAST(EXTRACT(epoch FROM now() - last_activity_at), 300) WHERE user_id=? AND project_id=? AND ended_at IS NULL AND last_activity_at > now() - interval '30 minutes' RETURNING id`. If no row: close any stale open session (`ended_at = last_activity_at`) and insert a new one.

### 8.8 `learning_event`
**Purpose:** append-only learning history (FR-111).
`id`, `project_id NN FK (CASCADE)`, `user_id NN FK (CASCADE)`, `session_id FK→learning_session (SET NULL)`, `type text NN ck (LESSON_OPENED, LESSON_COMPLETED, EXPLANATION_REQUESTED, QUIZ_ATTEMPTED, TOPIC_STATUS_CHANGED, PATH_GENERATED, HINT_USED, ANSWER_DISPUTED)`, `ref_type text NN`, `ref_id uuid NN` (polymorphic, no FK: history survives regeneration), `topic_id FK→topic (SET NULL)`, `payload jsonb NN D '{}'` (≤ 2 KB, e.g. score), `created_at`.

### 8.9 `topic_progress`
**Purpose:** current status per topic per learner (FR-058). One row, upserted.
`topic_id FK→topic (CASCADE)`, `user_id FK→app_user (CASCADE)`, `status text NN ck (NOT_STARTED, IN_PROGRESS, COMPLETED, SKIPPED)`, `source text NN ck (AUTO, MANUAL)`, `first_opened_at`, `completed_at`, `last_activity_at`, `updated_at`. PK `(topic_id, user_id)`. Upsert: `INSERT … ON CONFLICT (topic_id, user_id) DO UPDATE SET …`. Status changes are also written to `learning_event` (history) instead of duplicating progress rows. No row = NOT_STARTED.

### 8.10 `concept_mastery`
**Purpose:** current mastery estimate per concept (FR-114/115), recomputed from evaluations.
`project_id FK (CASCADE)`, `user_id FK (CASCADE)`, `concept_key text`, `score numeric(4,3)`, `weight_sum numeric(7,3) NN`, `evidence_count int NN`, `ai_evaluated_count int NN`, `band text NN ck (NOT_ENOUGH_DATA, NEEDS_REVIEW, DEVELOPING, STRONG)`, `last_evidence_at`, `updated_at`. PK `(project_id, user_id, concept_key)`. Upserted after grading, disputes, and resets.

---

## 9. AI settings & model configuration

### 9.1 `ai_runtime_config` (singleton)
| Column | Type | Notes |
|---|---|---|
| id | smallint PK | ck `id = 1` |
| ollama_base_url | text NN D `'http://localhost:11434'` | ck `ollama_base_url ~ '^https?://[^/@\s]+(:\d+)?/?$'` (no userinfo, so no credentials) |
| memory_mode | text NN D `'BALANCED'` | ck: `BALANCED, LOW_MEMORY, PERFORMANCE` |
| keep_alive | text NN D `'5m'` | Ollama duration string |
| memory_ceiling_bytes | bigint NN D 8053063680 | 7.5 GiB |
| max_concurrent_generations | smallint NN D 1 | ck 1..4 |
| thinking_allowance_tokens | integer NN D 1024 | |
| warm_on_open, prefetch_next_lesson | boolean NN D true | |
| show_thinking, coach_notes_enabled, log_prompts | boolean NN D false | |
| updated_at | timestamptz NN | |

### 9.2 `model_route`
**Purpose:** task → model routing with generation/context configuration (MODEL_ROUTING §3–4).
| Column | Type | Notes |
|---|---|---|
| task_type | text PK | ck: `TUTOR_CHAT, EXPLANATION, EXPLANATION_DEEP, LESSON_GENERATION, QUIZ_GENERATION, QUIZ_VERIFICATION, ANSWER_EVALUATION, QUICK_TASK, EMBEDDING` |
| model_name | text NN | ≤ 200 |
| fallback_model | text | Must be null for EMBEDDING (ck) |
| temperature | numeric(3,2) | ck 0..2 |
| num_ctx | integer | ck 512..131072 |
| num_predict | integer | ck 16..8192 |
| seed | integer | |
| think | boolean | Null = don't send |
| embedding_dim | integer | ck `(task_type = 'EMBEDDING') = (embedding_dim IS NOT NULL)`. Set from the probe when the model is assigned |
| updated_at | timestamptz NN | |
No FK to `model_profile`: models can disappear from Ollama, and availability is checked at runtime before inference. Default rows are inserted by the application on first start with the defaults from MODEL_ROUTING §4 (see MODEL_ROUTING §7.9 for why not a migration seed). "Reset to defaults" re-applies them.

### 9.3 `model_profile`
**Purpose:** discovered model metadata + local calibration (cache of `/api/tags` + `/api/show` + observations).
| Column | Type | Notes |
|---|---|---|
| model_name | text PK | |
| digest | text NN | |
| family, parameter_size, quantization | text | |
| size_bytes | bigint | |
| capabilities | text[] NN | e.g. `{completion,tools,thinking}` |
| context_length | integer | From `model_info.*.context_length` |
| embedding_length | integer | Embedding models |
| verified_embedding_dim | integer | From an actual `/api/embed` probe (e.g. 1024 for bge-m3) |
| thinking_values | jsonb | e.g. `[true]` |
| chars_per_token_code, chars_per_token_prose | real | EMA calibration |
| observed_resident | jsonb NN D `'{}'` | `{"8192": bytes}` from `/api/ps` |
| last_seen_at | timestamptz NN | |
| missing_since | timestamptz | Set when absent from `/api/tags` |
**Lifecycle:** upserted on discovery. Rows for removed models are kept (with `missing_since`) so calibration survives a re-pull.

### 9.4 `ai_generation_log`
Metadata only (SYSTEM_ARCHITECTURE §7.3): `id`, `created_at`, `project_id FK (SET NULL)`, `task_type`, `model`, `prompt_template`, `prompt_version`, `input_tokens`, `output_tokens`, `thinking_tokens`, `load_ms`, `first_token_ms`, `first_content_ms`, `total_ms`, `outcome text ck (OK, CANCELLED, TIMEOUT, INVALID_OUTPUT, REPAIRED, MODEL_UNAVAILABLE, ERROR)`, `schema_errors_count`, `repair_attempted`, `citations_total`, `citations_invalid`, `anchors_invalid`, `evidence_blocks`, `retrieval_top_score real`, `fallback_used`. **No prompt or response text.** Retention 90 days. Project link is nulled on project deletion (metrics are content-free).

---

## 10. Data lifecycle summary
| Data | Created | Updated | Deleted |
|---|---|---|---|
| Project + files | Import | Status/counters per stage | Project delete (cascade + workspace + cache purge) |
| Analysis facts (technologies, symbols, relations, deps, routes, modules) | Analysis | Replaced on re-analysis | With project / re-analysis |
| Index (versions, chunks, embeddings) | Indexing | Immutable per version | Superseded/failed versions async. With project |
| Caches (analysis, embeddings, explanations) | On demand | `last_used_at` | LRU caps, unreferenced purge, 90-day prune |
| Learning path/modules/topics | Path generation | Status (active/archived) | With project |
| Lessons | On demand | Versioning | Keep last 3 superseded. With topic |
| Quizzes/attempts/evaluations | On demand | Attempt grading | With topic/project |
| Progress (topic_progress, mastery, sessions) | Learning activity | Upserts | Reset (confirmed) / with project |
| History (learning_event) | Activity | Never | Reset / with project |
| AI config | App-inserted defaults on first start | Settings UI | Never (reset re-applies defaults) |
| Logs (jobs, generation log, errors) | Runtime | — | Retention jobs |

**Implemented retention (P10-11):** scheduled every 6 h (`codementor.maintenance.interval`, first run after 10 min).
- **Jobs:** finished jobs older than 30 days are deleted, keeping each project's latest 10.
- **Generation log:** 90 days.
- **Explanations:** removed when not served for 90 days.
- **Learning paths:** failed or abandoned (generating, no live job) paths are removed after 24 h.
- **Errors:** the latest 500 are kept.
- **Caches:** embedding and analysis caches are purged when unreferenced; a separate size cap isn't needed for the MVP.
- **Statistics:** PostgreSQL autovacuum keeps them up to date.

**Reset progress (FR-118):** deletes `topic_progress`, `concept_mastery`, `quiz_attempt` (cascade answers/evaluations), `learning_event`, `learning_session` for `(project_id, user_id)` in one transaction. Paths, lessons, and quizzes remain.

## 11. Migration plan (Flyway)
See §12 for conventions. Initial versions (M1–M9 add them as features land, never all at once):

| Version | Milestone | Content |
|---|---|---|
| `V001__platform_init.sql` ✅ | P1 | Extension `vector` (no-op when the init script created it), `app_user` + seed, `idempotency_key`, `error_event`. UUIDs are generated in the app, so `pgcrypto` isn't needed |
| `V002__jobs.sql` ✅ | P1 | `job` (incl. `params jsonb` for handler input), `job_event`. `job.project_id` gets its FK in `V020` |
| `V021__modulith_event_publication.sql` | P4 (moved from P3) | Spring Modulith JDBC schema. P3's events (`ProjectDeleting`, `ProjectDeleted`, `ProjectSourceReady`) are synchronous/after-commit and need no publication registry. It's added with the first asynchronous cross-module listener (analysis consuming `ProjectSourceReady`) |

> **Changed 2026-11-29 (Phase 1):** the event-publication table moved from `V002` to `V021`. Flyway runs with `out-of-order=false`, so a version can't be reserved and filled in later. Phase 1 has no domain events yet.
| `V010__ai_config.sql` ✅ | P2 | `ai_runtime_config`, `model_route`, `model_profile`, `ai_generation_log`. Default rows are inserted by the app (MODEL_ROUTING §7.9) |
| `V020__project_inventory.sql` ✅ | P3 | `project`, `project_language`, `project_file`, `processing_diagnostic`, FK `job.project_id → project(id)` **ON DELETE SET NULL** (changed: a failed import deletes its project, but its job must keep the failure reason), `job.error_hint`. `project.archive_sha256` nullable for GITHUB until downloaded. `project.active_index_version_id` and `project_file.module_node_id` are added in P4 with their target tables |
| `V030__analysis.sql` | M4 | `technology*`, `external_dependency`, `symbol`, `symbol_relation*`, `file_dependency`, `route`, `entry_point`, `module_*`, `file_analysis_cache` |
| `V040__indexing.sql` | M5 | `index_version`, `file_index_state`, `chunk` (+ generated tsvectors), `chunk_embedding`, `embedding_cache`, `vector_index_registry` + 1024 HNSW index, FK `project.active_index_version_id` |
| `V063__explanation_chat.sql` ✅ | P6 | `explanation`, `chat_message`. **Changed 2026-11-30:** planned as `V050`, but Phase 5 had already applied `V060`–`V062` and Flyway runs with `out-of-order=false` |
| `V066__assessment.sql` ✅ | P8 | `quiz`, `quiz_question` (+ `_concept`, `_reference`), `quiz_attempt` (one IN_PROGRESS per quiz and learner), `quiz_answer` (upsert key), `answer_evaluation`. **Changed 2026-11-30:** planned as `V070`; Flyway runs with `out-of-order=false` |
| `V065__lesson.sql` ✅ | P7 | `lesson` (partial unique: one READY per topic), `lesson_reference`. **Changed 2026-11-30:** planned as `V060b`; Flyway runs with `out-of-order=false`. `V064` is the G6 explanation/chat routing default |
| `V062__lesson_route_default.sql` ✅ | P5 (G5) | Data: `LESSON_GENERATION` route → gemma3:4b where the old default is untouched |
| `V060__learning.sql` | M7 | `learner_*`, `concept_candidate*`, `learning_path`, `learning_module`, `topic*`, `lesson`, `lesson_reference` |
| `V070__assessment.sql` | M8 | `quiz*`, `quiz_attempt`, `quiz_answer`, `answer_evaluation` |
| `V080__progress.sql` | M9 | `learning_session`, `learning_event`, `topic_progress`, `concept_mastery` |

## 12. Migration conventions
1. **Tool:** Flyway (Spring Boot auto-config). Location `backend/src/main/resources/db/migration`. `spring.flyway.validate-on-migrate=true`, `baseline-on-migrate=false`, `out-of-order=false`.
2. **Naming:** `V{NNN}__{module}_{description}.sql`, three-digit versions with gaps of 10 per module group, so related follow-ups (`V041__indexing_add_x.sql`) stay grouped. Repeatable `R__{name}.sql` for views/functions only (e.g. the prereq trigger function).
3. **Immutability:** an applied migration is **never edited**. Fixes are new migrations. The CI checksum check (Flyway validate) enforces it.
4. **No destructive changes without approval:** dropping or narrowing a column/table, or rewriting data, uses *expand → migrate → contract* across releases and requires owner approval (master instruction 15, NFR-022). Each contract step is documented in the PR.
5. **Data migrations:** SQL when set-based. Java migrations (`db/migration/V…__*.java`, Flyway `JavaMigration`) only when logic is needed. Always idempotent and transactional.
6. **Locks:** large-table index changes use `CREATE INDEX CONCURRENTLY` in a separate, non-transactional migration (`-- flyway:executeInTransaction=false`).
7. **Managed vector DDL:** HNSW indexes for a new embedding dimension are created at runtime by the `indexing` module (fixed template, integer dimension validated 1..4096 from the probe), registered in `vector_index_registry`. That's the only runtime DDL (SECURITY_ARCHITECTURE §12).
8. **Tests:** every migration runs in CI against Testcontainers (empty DB → latest). An upgrade test runs from the previous release's schema with seed data (TESTING_STRATEGY §6). A schema snapshot (`pg_dump --schema-only`) is diffed in review.
9. **Seed data:** only configuration seeds (local user, the 1024 vector index registry row; AI defaults are inserted by the app, MODEL_ROUTING §7.9). No demo projects or fake learning data.
