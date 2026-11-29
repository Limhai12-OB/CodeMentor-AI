-- Background job registry (DATABASE_DESIGN.md §3.3, BACKEND_ARCHITECTURE.md §6). Phase 1, task P1-13.
-- job.project_id gets its foreign key to project(id) in the Phase 3 migration that creates project.

CREATE TABLE job (
    id               uuid         PRIMARY KEY,
    project_id       uuid,
    type             text         NOT NULL CHECK (type IN ('IMPORT_PIPELINE', 'REANALYZE', 'REINDEX', 'GENERATE_PATH',
                                                           'GENERATE_LESSON_PREFETCH', 'GENERATE_QUIZ', 'GRADE_ATTEMPT')),
    status           text         NOT NULL CHECK (status IN ('QUEUED', 'RUNNING', 'CANCELLING', 'SUCCEEDED', 'FAILED',
                                                             'CANCELLED', 'INTERRUPTED')),
    stage            text,
    progress         numeric(5,4) CHECK (progress IS NULL OR (progress >= 0 AND progress <= 1)),
    counters         jsonb        NOT NULL DEFAULT '{}',
    stage_timings    jsonb        NOT NULL DEFAULT '{}',
    message          text         CHECK (char_length(message) <= 500),
    error_code       text,
    error_detail     text         CHECK (char_length(error_detail) <= 1000),
    cancel_requested boolean      NOT NULL DEFAULT false,
    params           jsonb        NOT NULL DEFAULT '{}',
    resume_state     jsonb,
    result_type      text,
    result_id        uuid,
    created_at       timestamptz  NOT NULL DEFAULT now(),
    started_at       timestamptz,
    updated_at       timestamptz  NOT NULL DEFAULT now(),
    finished_at      timestamptz
);
CREATE INDEX ix_job_project_created ON job (project_id, created_at DESC);
CREATE INDEX ix_job_active ON job (status) WHERE status IN ('QUEUED', 'RUNNING', 'CANCELLING', 'INTERRUPTED');

CREATE TABLE job_event (
    id         uuid        PRIMARY KEY,
    job_id     uuid        NOT NULL REFERENCES job (id) ON DELETE CASCADE,
    level      text        NOT NULL CHECK (level IN ('INFO', 'WARNING', 'ERROR')),
    stage      text,
    message    text        NOT NULL CHECK (char_length(message) <= 500),
    created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX ix_job_event_job ON job_event (job_id, created_at DESC, id DESC);
