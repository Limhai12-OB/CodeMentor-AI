-- AI settings and model configuration (DATABASE_DESIGN.md §9). Phase 2, task P2-01.
-- Default rows (runtime config and routes) are inserted by the application at startup
-- (AiSettingsInitializer), because the default Ollama URL depends on how CodeMentor is run
-- (localhost natively, host.docker.internal in Docker). See DATABASE_DESIGN.md §9 change note.

CREATE TABLE ai_runtime_config (
    id                         smallint     PRIMARY KEY CHECK (id = 1),
    ollama_base_url            text         NOT NULL CHECK (ollama_base_url ~ '^https?://[^/@\s]+(:[0-9]{1,5})?/?$'),
    memory_mode                text         NOT NULL DEFAULT 'BALANCED' CHECK (memory_mode IN ('BALANCED', 'LOW_MEMORY', 'PERFORMANCE')),
    keep_alive                 text         NOT NULL DEFAULT '5m' CHECK (keep_alive ~ '^(0|-1|[0-9]{1,4}[smh])$'),
    memory_ceiling_bytes       bigint       NOT NULL DEFAULT 8053063680 CHECK (memory_ceiling_bytes BETWEEN 1073741824 AND 137438953472),
    max_concurrent_generations smallint     NOT NULL DEFAULT 1 CHECK (max_concurrent_generations BETWEEN 1 AND 4),
    thinking_allowance_tokens  integer      NOT NULL DEFAULT 1024 CHECK (thinking_allowance_tokens BETWEEN 0 AND 8192),
    warm_on_open               boolean      NOT NULL DEFAULT true,
    prefetch_next_lesson       boolean      NOT NULL DEFAULT true,
    show_thinking              boolean      NOT NULL DEFAULT false,
    coach_notes_enabled        boolean      NOT NULL DEFAULT false,
    log_prompts                boolean      NOT NULL DEFAULT false,
    connection_version         integer      NOT NULL DEFAULT 1,
    routing_version            integer      NOT NULL DEFAULT 1,
    runtime_version            integer      NOT NULL DEFAULT 1,
    updated_at                 timestamptz  NOT NULL DEFAULT now()
);

CREATE TABLE model_route (
    task_type      text          PRIMARY KEY CHECK (task_type IN ('TUTOR_CHAT', 'EXPLANATION', 'EXPLANATION_DEEP', 'LESSON_GENERATION',
                                                                  'QUIZ_GENERATION', 'QUIZ_VERIFICATION', 'ANSWER_EVALUATION',
                                                                  'QUICK_TASK', 'EMBEDDING')),
    model_name     text          NOT NULL CHECK (char_length(model_name) BETWEEN 1 AND 200),
    fallback_model text          CHECK (char_length(fallback_model) <= 200),
    temperature    numeric(3, 2) CHECK (temperature BETWEEN 0 AND 2),
    num_ctx        integer       CHECK (num_ctx BETWEEN 512 AND 131072),
    num_predict    integer       CHECK (num_predict BETWEEN 16 AND 8192),
    seed           integer,
    think          boolean,
    embedding_dim  integer       CHECK (embedding_dim BETWEEN 1 AND 4096),
    updated_at     timestamptz   NOT NULL DEFAULT now(),
    CONSTRAINT ck_model_route_embedding CHECK ((task_type = 'EMBEDDING') = (embedding_dim IS NOT NULL)),
    CONSTRAINT ck_model_route_no_embedding_fallback CHECK (task_type <> 'EMBEDDING' OR fallback_model IS NULL)
);

CREATE TABLE model_profile (
    model_name             text        PRIMARY KEY,
    digest                 text        NOT NULL,
    family                 text,
    parameter_size         text,
    quantization           text,
    size_bytes             bigint,
    capabilities           text[]      NOT NULL DEFAULT '{}',
    context_length         integer,
    embedding_length       integer,
    verified_embedding_dim integer,
    thinking_values        jsonb,
    architecture           jsonb       NOT NULL DEFAULT '{}',   -- block_count, head_count_kv, key_length (KV-cache estimate)
    chars_per_token_code   real,
    chars_per_token_prose  real,
    observed_resident      jsonb       NOT NULL DEFAULT '{}',
    last_seen_at           timestamptz NOT NULL DEFAULT now(),
    missing_since          timestamptz,
    updated_at             timestamptz NOT NULL DEFAULT now()
);

-- Metadata only: never prompt or response text (SYSTEM_ARCHITECTURE.md §7.3).
CREATE TABLE ai_generation_log (
    id                   uuid        PRIMARY KEY,
    created_at           timestamptz NOT NULL DEFAULT now(),
    project_id           uuid,
    task_type            text        NOT NULL,
    model                text        NOT NULL,
    prompt_template      text,
    prompt_version       integer,
    input_tokens         integer,
    output_tokens        integer,
    thinking_tokens      integer,
    load_ms              integer,
    first_token_ms       integer,
    first_content_ms     integer,
    total_ms             integer,
    outcome              text        NOT NULL CHECK (outcome IN ('OK', 'CANCELLED', 'TIMEOUT', 'INVALID_OUTPUT', 'REPAIRED',
                                                                 'MODEL_UNAVAILABLE', 'ERROR')),
    schema_errors_count  integer     NOT NULL DEFAULT 0,
    repair_attempted     boolean     NOT NULL DEFAULT false,
    citations_total      integer,
    citations_invalid    integer,
    anchors_invalid      integer,
    evidence_blocks      integer,
    retrieval_top_score  real,
    fallback_used        boolean     NOT NULL DEFAULT false
);
CREATE INDEX ix_ai_generation_log_created ON ai_generation_log (created_at);
CREATE INDEX ix_ai_generation_log_task_model ON ai_generation_log (task_type, model, created_at);
