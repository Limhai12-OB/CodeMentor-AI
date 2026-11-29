-- Platform tables (DATABASE_DESIGN.md §3). Phase 1, task P1-11.

-- pgvector: created by the database init script as superuser in Docker Compose; IF NOT EXISTS keeps
-- this a no-op there and creates it in test databases (superuser).
CREATE EXTENSION IF NOT EXISTS vector;

-- Single local user (ADR-6). Learner tables reference it so multi-user needs no semantic migration.
CREATE TABLE app_user (
    id           uuid        PRIMARY KEY,
    display_name text        NOT NULL DEFAULT 'Local user' CHECK (char_length(display_name) <= 80),
    created_at   timestamptz NOT NULL DEFAULT now()
);

INSERT INTO app_user (id, display_name) VALUES ('00000000-0000-7000-8000-000000000001', 'Local user');

-- De-duplicates retried job-creating POSTs (API_CONTRACTS.md §2.7).
CREATE TABLE idempotency_key (
    key             text        NOT NULL CHECK (char_length(key) <= 100),
    scope           text        NOT NULL,
    request_hash    char(64)    NOT NULL,
    response_status smallint    NOT NULL,
    response_body   jsonb       NOT NULL,
    created_at      timestamptz NOT NULL DEFAULT now(),
    expires_at      timestamptz NOT NULL,
    CONSTRAINT pk_idempotency_key PRIMARY KEY (key, scope)
);
CREATE INDEX ix_idempotency_key_expires ON idempotency_key (expires_at);

-- Recent unexpected errors, metadata only (SYSTEM_ARCHITECTURE.md §7.5).
CREATE TABLE error_event (
    id              uuid        PRIMARY KEY,
    code            text        NOT NULL,
    correlation_id  text        NOT NULL,
    source          text        NOT NULL CHECK (char_length(source) <= 300),
    exception_class text        CHECK (char_length(exception_class) <= 300),
    created_at      timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX ix_error_event_created ON error_event (created_at DESC);
