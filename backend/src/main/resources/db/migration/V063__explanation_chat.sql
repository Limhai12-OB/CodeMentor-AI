-- Phase 6: explanation cache and tutor chat (DATABASE_DESIGN.md §6; FR-048, FR-082).
-- Planned as V050; Flyway runs with out-of-order=false and Phase 5 already applied V060–V062.

CREATE TABLE explanation (
    id               uuid          PRIMARY KEY,
    project_id       uuid          NOT NULL REFERENCES project (id) ON DELETE CASCADE,
    kind             text          NOT NULL CHECK (kind IN ('EXPLANATION', 'NARRATIVE')),
    target_type      text          NOT NULL CHECK (target_type IN ('FILE', 'SYMBOL', 'RANGE', 'CONCEPT', 'PROJECT')),
    target_key       text          NOT NULL CHECK (char_length(target_key) BETWEEN 1 AND 1000),
    file_id          uuid          REFERENCES project_file (id) ON DELETE CASCADE,
    symbol_id        uuid          REFERENCES symbol (id) ON DELETE SET NULL,
    start_line       integer       CHECK (start_line >= 1),
    end_line         integer       CHECK (end_line >= start_line),
    depth            text          NOT NULL CHECK (depth IN ('BEGINNER', 'INTERMEDIATE', 'ADVANCED')),
    content_sha256   char(64)      NOT NULL,
    index_version_id uuid          REFERENCES index_version (id) ON DELETE SET NULL,
    model            text          NOT NULL,
    prompt_template  text          NOT NULL,
    prompt_version   integer       NOT NULL,
    body_md          text          NOT NULL CHECK (char_length(body_md) <= 30000),
    citations        jsonb         NOT NULL DEFAULT '[]',
    evidence         jsonb         NOT NULL DEFAULT '[]',
    related          jsonb         NOT NULL DEFAULT '[]',
    limited_evidence boolean       NOT NULL DEFAULT false,
    stopped          boolean       NOT NULL DEFAULT false,
    fallback_used    boolean       NOT NULL DEFAULT false,
    created_at       timestamptz   NOT NULL DEFAULT now(),
    last_served_at   timestamptz   NOT NULL DEFAULT now(),
    CONSTRAINT uq_explanation_cache UNIQUE (project_id, target_key, content_sha256, depth, model, prompt_version)
);
CREATE INDEX ix_explanation_project_target ON explanation (project_id, target_key);
CREATE INDEX ix_explanation_last_served ON explanation (last_served_at);
CREATE INDEX ix_explanation_file ON explanation (file_id);
CREATE INDEX ix_explanation_symbol ON explanation (symbol_id);

CREATE TABLE chat_message (
    id               uuid          PRIMARY KEY,
    project_id       uuid          NOT NULL REFERENCES project (id) ON DELETE CASCADE,
    user_id          uuid          NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
    role             text          NOT NULL CHECK (role IN ('USER', 'ASSISTANT')),
    content          text          NOT NULL CHECK (char_length(content) <= 30000),
    citations        jsonb         NOT NULL DEFAULT '[]',
    evidence         jsonb         NOT NULL DEFAULT '[]',
    limited_evidence boolean       NOT NULL DEFAULT false,
    model            text,
    outcome          text          CHECK (outcome IN ('OK', 'STOPPED', 'FAILED')),
    created_at       timestamptz   NOT NULL DEFAULT now()
);
CREATE INDEX ix_chat_message_project_user_created ON chat_message (project_id, user_id, created_at);
