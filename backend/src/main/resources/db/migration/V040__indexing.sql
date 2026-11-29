-- Phase 4b: search index (DATABASE_DESIGN.md §5, INDEXING_STRATEGY.md §3–5).

CREATE TABLE index_version (
    id                      uuid PRIMARY KEY,
    project_id              uuid        NOT NULL REFERENCES project (id) ON DELETE CASCADE,
    status                  text        NOT NULL CHECK (status IN ('BUILDING', 'READY', 'STALE', 'FAILED', 'SUPERSEDED')),
    -- Set when embedding starts (probe result), so chunks + keyword search exist before Ollama is
    -- reachable. A READY version always has them.
    embedding_model         text,
    embedding_model_digest  text,
    embedding_dim           integer     CHECK (embedding_dim BETWEEN 1 AND 4096),
    chunker_version         text        NOT NULL,
    analysis_version        text        NOT NULL,
    chunk_count             integer     NOT NULL DEFAULT 0,
    embedded_count          integer     NOT NULL DEFAULT 0,
    error_code              text,
    created_at              timestamptz NOT NULL DEFAULT now(),
    completed_at            timestamptz,
    CONSTRAINT ck_index_version_ready_model
        CHECK (status NOT IN ('READY', 'STALE') OR (embedding_model IS NOT NULL AND embedding_dim IS NOT NULL))
);
CREATE UNIQUE INDEX uq_index_version_building ON index_version (project_id) WHERE status = 'BUILDING';
CREATE INDEX ix_index_version_project ON index_version (project_id, created_at DESC);

ALTER TABLE project ADD COLUMN active_index_version_id uuid
    REFERENCES index_version (id) ON DELETE SET NULL DEFERRABLE INITIALLY DEFERRED;

CREATE TABLE file_index_state (
    index_version_id  uuid        NOT NULL REFERENCES index_version (id) ON DELETE CASCADE,
    file_id           uuid        NOT NULL REFERENCES project_file (id) ON DELETE CASCADE,
    content_sha256    char(64)    NOT NULL,
    status            text        NOT NULL CHECK (status IN ('PENDING', 'CHUNKED', 'EMBEDDED', 'SKIPPED', 'FAILED')),
    chunk_count       integer     NOT NULL DEFAULT 0,
    updated_at        timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (index_version_id, file_id)
);

CREATE TABLE chunk (
    id                  uuid PRIMARY KEY,
    project_id          uuid        NOT NULL REFERENCES project (id) ON DELETE CASCADE,
    index_version_id    uuid        NOT NULL REFERENCES index_version (id) ON DELETE CASCADE,
    file_id             uuid        NOT NULL REFERENCES project_file (id) ON DELETE CASCADE,
    symbol_id           uuid        REFERENCES symbol (id) ON DELETE SET NULL,
    parent_symbol_id    uuid        REFERENCES symbol (id) ON DELETE SET NULL,
    kind                text        NOT NULL CHECK (kind IN ('METHOD', 'CLASS_HEADER', 'TYPE', 'FUNCTION', 'COMPONENT', 'DOC', 'CONFIG',
                                                             'MODULE_CODE', 'WINDOW')),
    language            text        NOT NULL,
    start_line          integer     NOT NULL,
    end_line            integer     NOT NULL,
    part                smallint    NOT NULL DEFAULT 1,
    parts               smallint    NOT NULL DEFAULT 1,
    header              text        NOT NULL CHECK (char_length(header) <= 600),
    content             text        NOT NULL CHECK (char_length(content) <= 16000),
    content_sha256      char(64)    NOT NULL,
    token_estimate      integer     NOT NULL,
    roles               text[]      NOT NULL DEFAULT '{}',
    related_symbol_ids  uuid[]      NOT NULL DEFAULT '{}',
    search_a            text,
    search_b            text,
    search_c            text,
    search_d            text,
    tsv                 tsvector GENERATED ALWAYS AS (
                            setweight(to_tsvector('simple', coalesce(search_a, '')), 'A') ||
                            setweight(to_tsvector('simple', coalesce(search_b, '')), 'B') ||
                            setweight(to_tsvector('simple', coalesce(search_c, '')), 'C') ||
                            setweight(to_tsvector('simple', coalesce(search_d, '')), 'D')) STORED,
    tsv_en              tsvector GENERATED ALWAYS AS (
                            CASE WHEN kind = 'DOC' THEN to_tsvector('english', coalesce(search_c, '') || ' ' || content) END) STORED,
    created_at          timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT ck_chunk_lines CHECK (start_line >= 1 AND end_line >= start_line),
    CONSTRAINT ck_chunk_parts CHECK (part >= 1 AND part <= parts)
);
CREATE INDEX ix_chunk_version ON chunk (index_version_id);
CREATE INDEX ix_chunk_file ON chunk (file_id, start_line);
CREATE INDEX ix_chunk_symbol ON chunk (symbol_id);
CREATE INDEX ix_chunk_tsv ON chunk USING gin (tsv);
CREATE INDEX ix_chunk_tsv_en ON chunk USING gin (tsv_en) WHERE kind = 'DOC';

CREATE TABLE chunk_embedding (
    chunk_id          uuid PRIMARY KEY REFERENCES chunk (id) ON DELETE CASCADE,
    project_id        uuid        NOT NULL REFERENCES project (id) ON DELETE CASCADE,
    index_version_id  uuid        NOT NULL REFERENCES index_version (id) ON DELETE CASCADE,
    model             text        NOT NULL,
    dim               integer     NOT NULL,
    embedding         vector      NOT NULL,
    created_at        timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT ck_chunk_embedding_dim CHECK (vector_dims(embedding) = dim)
);
CREATE INDEX ix_ce_version ON chunk_embedding (index_version_id, dim);

CREATE TABLE embedding_cache (
    content_sha256  char(64)    NOT NULL,
    model           text        NOT NULL,
    model_digest    text,
    dim             integer     NOT NULL,
    embedding       vector      NOT NULL,
    created_at      timestamptz NOT NULL DEFAULT now(),
    last_used_at    timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (content_sha256, model),
    CONSTRAINT ck_embedding_cache_dim CHECK (vector_dims(embedding) = dim)
);
CREATE INDEX ix_embedding_cache_lru ON embedding_cache (last_used_at);

CREATE TABLE vector_index_registry (
    dim         integer PRIMARY KEY CHECK (dim BETWEEN 1 AND 4096),
    index_name  text        NOT NULL UNIQUE,
    opclass     text        NOT NULL DEFAULT 'vector_cosine_ops',
    created_at  timestamptz NOT NULL DEFAULT now()
);

-- HNSW for the verified bge-m3 dimension (probe 2026-11-29: 1024). Other dimensions get their index
-- through managed DDL when a probe reports them (INDEXING_STRATEGY §4.2).
CREATE INDEX ix_ce_hnsw_1024 ON chunk_embedding
    USING hnsw ((embedding::vector(1024)) vector_cosine_ops) WITH (m = 16, ef_construction = 64)
    WHERE dim = 1024;
INSERT INTO vector_index_registry (dim, index_name) VALUES (1024, 'ix_ce_hnsw_1024');
