# CodeMentor AI — Indexing Strategy & Retrieval Queries

Version 1.0 · 2026-11-29 · Companion to [DATABASE_DESIGN.md](DATABASE_DESIGN.md) · Retrieval semantics per [RAG_SPECIFICATION.md](../ai/RAG_SPECIFICATION.md)

## 1. Principles
1. **Index for real query patterns.** Every index below names the queries it serves. No speculative indexes.
2. **Every project-scoped query filters by `project_id` first.** Composite indexes lead with it.
3. **Bulk writes are measured.** Analysis/indexing insert thousands of rows, so index count on hot write tables (`symbol`, `chunk`, `symbol_relation`) is kept minimal. Heavy indexes (HNSW) are built after bulk load where possible.
4. **FK columns are indexed** when the parent is deleted or joined often (PostgreSQL doesn't index FKs automatically. Cascading deletes need them).

## 2. B-tree & GIN indexes by table

| Table | Index | Type | Serves |
|---|---|---|---|
| project | `ix_project_last_opened (last_opened_at DESC NULLS LAST)` | btree | Projects list, dashboard (`sort=lastOpenedAt`) |
| | `ix_project_archive_sha (archive_sha256)` | btree | Duplicate detection (FR-020) |
| | `ix_project_github (source_url, commit_sha) WHERE source_type='GITHUB'` | partial btree | GitHub duplicate detection |
| project_file | `uq_project_file_path (project_id, path)` | unique btree | PathGuard allow-list lookup, file content by path |
| | `ix_project_file_tree (project_id, parent_path, kind, name)` | btree | Lazy tree children, ordered (dirs first, by name) |
| | `ix_project_file_sha (sha256)` | btree | Cache-purge `NOT EXISTS`, incremental diff |
| | `ix_project_file_flags (project_id) WHERE is_sensitive OR is_ignored` | partial | Overview counts drill-down |
| | `ix_project_file_module (module_node_id)` | btree | Module → files drawer |
| processing_diagnostic | `ix_diag_project_stage (project_id, stage)` | btree | Stage reset delete, overview diagnostics |
| | `ix_diag_file (file_id)` | btree | Per-file diagnostics in viewer. FK cascade |
| job | `ix_job_project_created (project_id, created_at DESC)` | btree | Project jobs |
| | `ix_job_active (status) WHERE status IN ('QUEUED','RUNNING','CANCELLING','INTERRUPTED')` | partial | Jobs indicator, startup recovery |
| job_event | `ix_job_event_job (job_id, created_at)` | btree | Job log, cascade |
| technology | `uq (project_id, name)` | unique | Overview |
| technology_evidence | `ix_tech_evidence_tech (technology_id)`, `ix_tech_evidence_file (file_id)` | btree | Evidence popover, cascade |
| symbol | `ix_symbol_file_line (file_id, start_line)` | btree | Outline, "symbol at line" (go-to-definition, range → enclosing symbol) |
| | `ix_symbol_project_name (project_id, lower(name) text_pattern_ops)` | btree | Symbol search (exact/prefix), command palette |
| | `ix_symbol_project_qname (project_id, qualified_name)` | btree | Resolution, re-linking anchors by qualified name |
| | `ix_symbol_parent (parent_id)` | btree | Children, cascade |
| | `ix_symbol_roles (roles) USING gin` | GIN | Layer detection, concept rules (`roles @> '{SPRING_SERVICE}'`) |
| symbol_relation | `ix_rel_from (from_symbol_id, kind)` | btree | Callees/outgoing relations |
| | `ix_rel_to (to_symbol_id, kind)` | btree | Callers/incoming ("called by", "implemented by") |
| | `ix_rel_project_kind (project_id, kind)` | btree | Flow tracing seeds, metrics |
| symbol_relation_candidate | PK `(relation_id, symbol_id)` + `ix_src_symbol (symbol_id)` | btree | Ambiguous display, cascade |
| file_dependency | `ix_fdep_from (from_file_id)`, `ix_fdep_to (to_file_id)` | btree | Related files, module graph build |
| route | `ix_route_project (project_id, framework)`, `ix_route_handler (handler_symbol_id)` | btree | Overview routes, flow entry |
| entry_point | `ix_entry_project (project_id)` | btree | Overview |
| module_node | `uq (project_id, module_key)` | unique | Graph |
| module_edge | PK + `ix_medge_to (to_module_id)` | btree | Graph, cascade |
| file_analysis_cache | PK `(content_sha256, language, analyzer_version)`, `ix_fac_lru (last_used_at)` | btree | Cache hit, LRU eviction |
| index_version | `ix_iv_project (project_id, status)` + partial unique `(project_id) WHERE status='BUILDING'` | btree | Active/building lookup |
| file_index_state | PK `(index_version_id, file_id)` + `ix_fis_status (index_version_id, status)` | btree | Resume pending files |
| chunk | `ix_chunk_version_file (index_version_id, file_id, start_line)` | btree | Chunks of a file, neighbour lookup |
| | `ix_chunk_symbol (symbol_id)` | btree | Target symbol → chunks |
| | `ix_chunk_sha (content_sha256)` | btree | Cache purge, embedding cache join |
| | `ix_chunk_tsv (tsv) USING gin` | GIN | Keyword search |
| | `ix_chunk_tsv_en (tsv_en) USING gin WHERE tsv_en IS NOT NULL` | partial GIN | Prose search on docs |
| chunk_embedding | `ix_ce_version (index_version_id)` | btree | Pending-embedding detection, exact search path |
| | HNSW per dimension (§4) | hnsw | Semantic search |
| embedding_cache | PK `(content_sha256, model)`, `ix_ec_lru (last_used_at)` | btree | Cache hit, LRU |
| explanation | `uq_explanation_key (project_id, target_key, content_sha256, depth, model, prompt_version)` | unique | Cache lookup |
| | `ix_explanation_served (last_served_at)` | btree | Prune |
| chat_message | `ix_chat_project_created (project_id, created_at DESC, id DESC)` | btree | Cursor pagination |
| learning_path | partial unique `(project_id, user_id) WHERE status='ACTIVE'`, `ix_lp_project (project_id, status)` | btree | Active path, archived list |
| learning_module | `uq (path_id, position)` | unique deferrable | Ordered modules |
| topic | `uq (module_id, position)`, `ix_topic_path (path_id)` | btree | Map rendering, path-wide queries |
| topic_prerequisite | PK + `ix_tp_prereq (prerequisite_topic_id)` | btree | "Required by", cascade |
| topic_anchor | `ix_ta_topic (topic_id, position)`, `ix_ta_file (file_id)` | btree | Lesson context, "where is this file taught" |
| lesson | `uq (topic_id, version)`, partial unique `(topic_id) WHERE status='READY'` | btree | Current lesson |
| lesson_reference | `ix_lr_lesson (lesson_id, position)`, `ix_lr_file (file_id)` | btree | Rendering, re-validation |
| quiz | `ix_quiz_topic (topic_id, created_at DESC)`, `ix_quiz_project (project_id, created_at DESC)` | btree | Practice lists |
| quiz_question | `uq (quiz_id, position)` | unique | Runner |
| quiz_question_concept | PK + `ix_qqc_concept (concept_key)` | btree | Weak-area quiz selection, mastery |
| quiz_attempt | `ix_attempt_quiz_user (quiz_id, user_id, started_at DESC)` | btree | Attempts per quiz |
| quiz_answer | `uq (attempt_id, question_id)`, `ix_answer_pending (status) WHERE status='PENDING'` | btree | Upsert answers, pending grading |
| answer_evaluation | `ix_eval_answer (answer_id, created_at)` | btree | History, cascade |
| learning_session | partial unique `(user_id, project_id) WHERE ended_at IS NULL`, `ix_ls_project_started (project_id, started_at DESC)` | btree | Open-session update, history |
| learning_event | `ix_le_project_created (project_id, user_id, created_at DESC, id DESC)` | btree | History cursor pagination, filtered by type in-memory or via `ix_le_type (project_id, type, created_at DESC)` |
| | `ix_le_session (session_id)` | btree | Session detail, SET NULL |
| topic_progress | PK `(topic_id, user_id)` | btree | Upsert, map status join |
| concept_mastery | PK `(project_id, user_id, concept_key)` | btree | Upsert, progress page |
| ai_generation_log | `ix_gl_created (created_at)`, `ix_gl_task_model (task_type, model, created_at)` | btree | Retention, evaluation stats |
| idempotency_key | PK `(key, scope)`, `ix_idem_expires (expires_at)` | btree | Dedupe, purge |

## 3. Full-text search

### 3.1 Configuration
- **Code text** uses the built-in `simple` configuration (lower-casing, no stemming, no stop words), because code identifiers mustn't be stemmed ("users" ≠ "user" for an identifier search, but identifier splitting already yields `user`).
- **Identifier splitting happens in the application** before storage (`search_a`…`search_d`, RAG §3.3): `getPetById` → `get pet by id getpetbyid`, `snake_case_name` → `snake case name snake_case_name`, path segments split on `/ . - _`.
- **Weights:** A = symbol + parent names, B = path + roles + annotations, C = doc comments, D = body identifiers/literals.
- **Prose** (`kind = 'DOC'`): an additional `tsv_en` with the `english` configuration (stemming).

### 3.2 Keyword query
```sql
-- :p project, :v active index version, :q user query (raw), :qs identifier-split query
WITH q AS (
  SELECT websearch_to_tsquery('simple', :qs) AS tq,
         websearch_to_tsquery('english', :q)  AS tq_en
)
SELECT c.id, c.file_id, c.start_line, c.end_line,
       ts_rank_cd(c.tsv, q.tq, 32)
         + COALESCE(ts_rank_cd(c.tsv_en, q.tq_en, 32), 0) * 0.8 AS rank
FROM chunk c
JOIN project_file f ON f.id = c.file_id
CROSS JOIN q
WHERE c.project_id = :p
  AND c.index_version_id = :v
  AND NOT f.is_sensitive
  AND (c.tsv @@ q.tq OR c.tsv_en @@ q.tq_en)
  -- optional filters: AND c.language = ANY(:langs) AND f.path LIKE :prefix ESCAPE '\' AND f.role = ANY(:roles)
ORDER BY rank DESC
LIMIT 40;
```
Snippet highlighting is computed in the application from the matched terms (cheaper and more controllable than `ts_headline` on code).

## 4. Vector search (pgvector)

### 4.1 Storage & dimension
- `chunk_embedding.embedding` is an **untyped `vector` column** with `CHECK (vector_dims(embedding) = dim)`, so the schema accepts whatever dimension the configured embedding model produces.
- **Verified dimension:** bge-m3 on the owner's machine returns **1024** dimensions, L2-normalised (probe 2026-11-29). The probe runs again whenever the embedding model or its digest changes. The result is stored in `model_profile.verified_embedding_dim`, `model_route.embedding_dim`, and `index_version.embedding_dim`.
- Storage per vector: 1024 × 4 bytes + 8 ≈ **4.1 KB**. 50 000 chunks ≈ 205 MB of vectors + HNSW graph (≈ 1–1.5× vector size for m=16) ≈ **0.4–0.5 GB per large project** [Estimate].

### 4.2 Index per dimension (expression + partial index)
pgvector needs a fixed dimension to index, so we use its documented pattern for mixed dimensions: an expression index casting to a typed vector, restricted with a partial predicate.
```sql
-- created by migration V040 for the verified bge-m3 dimension; other dims via managed DDL (DATABASE_DESIGN §12.7)
CREATE INDEX ix_ce_hnsw_1024
  ON chunk_embedding
  USING hnsw ((embedding::vector(1024)) vector_cosine_ops)
  WITH (m = 16, ef_construction = 64)
  WHERE dim = 1024;
```
- **Operator class:** `vector_cosine_ops`. bge-m3 vectors are already normalised, so inner product (`vector_ip_ops`, `<#>`) would rank identically and is slightly cheaper. We keep cosine because it's correct for any future model that doesn't normalise. A measured switch is possible for normalised models (recorded in `vector_index_registry.opclass`).
- **Build:** HNSW is built incrementally as rows are inserted. For first-time indexing of large projects, insertion cost is acceptable for ≤ 100k rows [Estimate, measured M5]. `maintenance_work_mem` is set to 512 MB for the session doing bulk embedding inserts.

### 4.3 Project-scoped similarity search
Approximate HNSW search returns the nearest neighbours *globally* and then applies `WHERE` filters, which can return too few rows when many projects exist. Strategy:

| Project size (embedded chunks) | Method |
|---|---|
| ≤ 20 000 | **Exact search**: filter by `index_version_id` via btree, compute distances, sort. 20k × 1024-d distance computations take roughly tens of ms [Estimate]. 100% recall |
| > 20 000 | **HNSW with iterative index scan** (pgvector ≥ 0.8): `SET LOCAL hnsw.iterative_scan = relaxed_order; SET LOCAL hnsw.ef_search = 80; SET LOCAL hnsw.max_scan_tuples = 40000;` so filtering doesn't starve results |

```sql
-- exact path (small projects): the ORDER BY deliberately uses the UNCAST column, which doesn't match the
-- HNSW expression index, so the planner filters via ix_ce_version and computes exact distances (100% recall)
SELECT ce.chunk_id, ce.embedding <=> :qv AS distance
FROM chunk_embedding ce
WHERE ce.index_version_id = :v AND ce.dim = 1024
ORDER BY ce.embedding <=> :qv
LIMIT 40;

-- HNSW path (large projects)
BEGIN;
SET LOCAL hnsw.iterative_scan = relaxed_order;
SET LOCAL hnsw.ef_search = 80;
SELECT ce.chunk_id, (ce.embedding::vector(1024)) <=> :qv::vector(1024) AS distance
FROM chunk_embedding ce
WHERE ce.dim = 1024 AND ce.index_version_id = :v
ORDER BY (ce.embedding::vector(1024)) <=> :qv::vector(1024)
LIMIT 40;
COMMIT;
```
- The cast and predicate (`embedding::vector(1024)`, `dim = 1024`) must match the index expression exactly for the planner to use it. The query builder takes the dimension from `index_version.embedding_dim` (validated integer), never from user input.
- Sensitive files never have chunks. A defensive join to `project_file` (`NOT is_sensitive`) is applied in the hybrid query (§5).
- Path choice is automatic from `index_version.embedded_count`. Thresholds are tuned in M5 with the retrieval suite (recall vs latency).

## 5. Hybrid retrieval query (RRF in SQL)

Fusion runs in SQL for a single round trip. Structural expansion and diversity filtering run in the application afterwards (RAG_SPECIFICATION §5.3–5.4).
```sql
WITH
kw AS (
  SELECT c.id AS chunk_id,
         row_number() OVER (ORDER BY ts_rank_cd(c.tsv, websearch_to_tsquery('simple', :qs), 32) DESC) AS r
  FROM chunk c
  WHERE c.index_version_id = :v
    AND c.tsv @@ websearch_to_tsquery('simple', :qs)
  ORDER BY r LIMIT 40
),
vec AS (
  SELECT ce.chunk_id,
         row_number() OVER (ORDER BY (ce.embedding::vector(1024)) <=> :qv::vector(1024)) AS r
  FROM chunk_embedding ce
  WHERE ce.index_version_id = :v AND ce.dim = 1024
  ORDER BY (ce.embedding::vector(1024)) <=> :qv::vector(1024)
  LIMIT 40
),
sym AS (
  SELECT c.id AS chunk_id, row_number() OVER (ORDER BY length(s.qualified_name)) AS r
  FROM symbol s JOIN chunk c ON c.symbol_id = s.id AND c.index_version_id = :v
  WHERE s.project_id = :p AND lower(s.name) = ANY(:identifiers)
  LIMIT 10
),
fused AS (
  SELECT chunk_id, SUM(score) AS score, array_agg(src) AS sources FROM (
    SELECT chunk_id, 1.0 / (60 + r) AS score, 'KEYWORD'  AS src FROM kw
    UNION ALL SELECT chunk_id, 1.0 / (60 + r), 'SEMANTIC' FROM vec
    UNION ALL SELECT chunk_id, 1.5 / (60 + r), 'SYMBOL'   FROM sym
  ) u GROUP BY chunk_id
)
SELECT c.id, c.file_id, f.path, c.symbol_id, c.kind, c.start_line, c.end_line,
       c.header, c.content, c.token_estimate, fu.score, fu.sources
FROM fused fu
JOIN chunk c        ON c.id = fu.chunk_id
JOIN project_file f ON f.id = c.file_id
WHERE NOT f.is_sensitive
  -- user filters (FR-036): AND c.language = ANY(:langs) AND f.path LIKE :prefix ESCAPE '\'
  --                        AND f.role = ANY(:roles) AND c.kind = ANY(:kinds)
ORDER BY fu.score DESC
LIMIT 30;
```
- When embeddings are incomplete or Ollama is unavailable (no `:qv`), the `vec` CTE is omitted and the response reports `KEYWORD_ONLY`.
- User filters are applied **inside** each CTE when selective (path prefix, language), to keep candidate lists relevant. The planner variant is chosen by the query builder.
- Weights (1.0 / 1.0 / 1.5) and k (60) are configuration values tuned on DS-RET (AI_EVALUATION §4).

## 6. Structural queries (examples)

```sql
-- Callers of a symbol (EXACT + NAME_MATCH), for "Related code" and context expansion
SELECT r.kind, r.confidence, s.id, s.qualified_name, s.file_id, s.start_line, r.source_line
FROM symbol_relation r JOIN symbol s ON s.id = r.from_symbol_id
WHERE r.to_symbol_id = :symbol AND r.kind = 'CALLS' AND r.confidence IN ('EXACT','NAME_MATCH');

-- Enclosing symbol for a selected range (innermost)
SELECT id, kind, name FROM symbol
WHERE file_id = :file AND start_line <= :start AND end_line >= :end
ORDER BY (end_line - start_line) ASC LIMIT 1;

-- Lazy tree children (dirs first)
SELECT id, kind, name, path, language, role, size_bytes, child_count, is_ignored, is_sensitive, parse_status
FROM project_file
WHERE project_id = :p AND parent_path = :dir
ORDER BY kind DESC /* DIR before FILE */, name;
```

## 7. Write-path considerations
- **Bulk inserts:** symbols, relations, chunks are inserted with JDBC batches of 500 (or `COPY` via the PG driver for chunks). One transaction per file for analysis (idempotent per-file replacement) and per 64-chunk batch for embeddings.
- **Generated tsvector columns** add CPU at insert time, which is acceptable (no extra round trips) and keeps FTS consistent.
- **Index count on `chunk`** is kept to 5 (version+file, symbol, sha, tsv, tsv_en). HNSW lives on `chunk_embedding`, so keyword search is available before embedding inserts maintain the graph.
- **After bulk load:** `ANALYZE chunk, chunk_embedding, symbol, symbol_relation` at the end of each stage so plans use fresh statistics (important for the exact vs HNSW path choice).

## 8. Maintenance
| Task | Schedule | Notes |
|---|---|---|
| Autovacuum | Default, plus `autovacuum_vacuum_scale_factor = 0.05` on `chunk`, `chunk_embedding`, `symbol_relation` | Superseded index versions create dead tuples in bulk |
| `ANALYZE` | End of each pipeline stage | §7 |
| `REINDEX INDEX CONCURRENTLY ix_ce_hnsw_*` | On demand (Settings › Maintenance) if recall drops after many deletes | Rarely needed for local scale |
| Cache LRU eviction | Daily | `file_analysis_cache` 500 MB, `embedding_cache` 1 GB defaults |
| Retention jobs | Daily | DATABASE_DESIGN §10 |
| Size monitoring | Settings › Privacy & data | `pg_total_relation_size` per table group + per-project estimate |

## 9. Partitioning & scale
Not used in the MVP. Expected scale (≤ 20 projects, ≤ ~100k chunks each, NFR-040/041) fits comfortably in single tables with the indexes above. If needed later, `chunk` and `chunk_embedding` could be list-partitioned by `project_id` (dropping a project then becomes a partition drop, and HNSW per partition fixes filtered recall). The schema keeps `project_id` on these tables to allow that without redesign.
