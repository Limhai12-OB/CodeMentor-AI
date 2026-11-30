-- Phase 7: lessons (DATABASE_DESIGN.md §7.7–7.8; FR-059, FR-060). Planned as V060b; Flyway runs
-- with out-of-order=false, so it follows the applied versions.

CREATE TABLE lesson (
    id               uuid        PRIMARY KEY,
    topic_id         uuid        NOT NULL REFERENCES topic (id) ON DELETE CASCADE,
    version          integer     NOT NULL CHECK (version >= 1),
    status           text        NOT NULL CHECK (status IN ('GENERATING', 'READY', 'FAILED', 'SUPERSEDED')),
    depth            text        NOT NULL CHECK (depth IN ('BEGINNER', 'INTERMEDIATE', 'ADVANCED')),
    body_md          text        CHECK (char_length(body_md) <= 40000),
    sections         jsonb,
    model            text,
    prompt_template  text,
    prompt_version   integer,
    index_version_id uuid        REFERENCES index_version (id) ON DELETE SET NULL,
    word_count       integer,
    created_at       timestamptz NOT NULL DEFAULT now(),
    completed_at     timestamptz,
    CONSTRAINT uq_lesson_version UNIQUE (topic_id, version)
);
-- One current lesson per topic (FR-060: the previous READY becomes SUPERSEDED in the same transaction).
CREATE UNIQUE INDEX uq_lesson_ready ON lesson (topic_id) WHERE status = 'READY';

CREATE TABLE lesson_reference (
    id             uuid     PRIMARY KEY,
    lesson_id      uuid     NOT NULL REFERENCES lesson (id) ON DELETE CASCADE,
    kind           text     NOT NULL CHECK (kind IN ('CITATION', 'EXCERPT', 'ANCHOR')),
    position       smallint NOT NULL,
    evidence_label text,
    file_id        uuid     NOT NULL REFERENCES project_file (id) ON DELETE CASCADE,
    symbol_id      uuid     REFERENCES symbol (id) ON DELETE SET NULL,
    start_line     integer  NOT NULL CHECK (start_line >= 1),
    end_line       integer  NOT NULL CHECK (end_line >= start_line)
);
CREATE INDEX ix_lesson_reference_lesson ON lesson_reference (lesson_id);
CREATE INDEX ix_lesson_reference_file ON lesson_reference (file_id);
