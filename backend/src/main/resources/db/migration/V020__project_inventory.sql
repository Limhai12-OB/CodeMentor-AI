-- Phase 3: imported projects and their file inventory (DATABASE_DESIGN.md §4.1–4.4).
-- Columns that reference Phase 4 tables (project.active_index_version_id, project_file.module_node_id)
-- are added by the Phase 4 migrations together with their target tables.

CREATE TABLE project (
    id                     uuid PRIMARY KEY,
    name                   text        NOT NULL CHECK (char_length(name) BETWEEN 1 AND 120),
    status                 text        NOT NULL CHECK (status IN ('IMPORTING', 'ANALYZING', 'INDEXING', 'READY', 'PARTIAL', 'FAILED')),
    source_type            text        NOT NULL CHECK (source_type IN ('ZIP', 'GITHUB')),
    source_url             text,
    source_ref             text,
    commit_sha             char(40)    CHECK (commit_sha ~ '^[0-9a-f]{40}$'),
    archive_sha256         char(64)    CHECK (archive_sha256 ~ '^[0-9a-f]{64}$'),
    original_filename      text        CHECK (char_length(original_filename) <= 255),
    size_bytes             bigint      NOT NULL DEFAULT 0,
    disk_usage_bytes       bigint      NOT NULL DEFAULT 0,
    file_count             integer     NOT NULL DEFAULT 0,
    source_file_count      integer     NOT NULL DEFAULT 0,
    ignored_file_count     integer     NOT NULL DEFAULT 0,
    sensitive_file_count   integer     NOT NULL DEFAULT 0,
    binary_file_count      integer     NOT NULL DEFAULT 0,
    diagnostic_file_count  integer     NOT NULL DEFAULT 0,
    focus_paths            text[]      NOT NULL DEFAULT '{}',
    analysis_version       text,
    created_at             timestamptz NOT NULL DEFAULT now(),
    updated_at             timestamptz NOT NULL DEFAULT now(),
    analyzed_at            timestamptz,
    indexed_at             timestamptz,
    last_opened_at         timestamptz,
    -- GitHub archives are hashed once downloaded (inside the import job); uploads are hashed on arrival.
    CONSTRAINT ck_project_archive_hash CHECK (source_type = 'GITHUB' OR archive_sha256 IS NOT NULL),
    CONSTRAINT ck_project_github_source CHECK (source_type <> 'GITHUB' OR (source_url IS NOT NULL AND commit_sha IS NOT NULL))
);
CREATE INDEX ix_project_archive_sha256 ON project (archive_sha256);
CREATE INDEX ix_project_source_commit ON project (source_url, commit_sha) WHERE source_type = 'GITHUB';

CREATE TABLE project_language (
    project_id  uuid    NOT NULL REFERENCES project (id) ON DELETE CASCADE,
    language    text    NOT NULL,
    file_count  integer NOT NULL,
    loc         integer NOT NULL,
    PRIMARY KEY (project_id, language)
);

CREATE TABLE project_file (
    id                uuid PRIMARY KEY,
    project_id        uuid        NOT NULL REFERENCES project (id) ON DELETE CASCADE,
    kind              text        NOT NULL CHECK (kind IN ('FILE', 'DIR')),
    path              text        NOT NULL CHECK (char_length(path) BETWEEN 1 AND 1024
                                                  AND path !~ '^/' AND path !~ '(^|/)\.\.(/|$)' AND position('\' IN path) = 0),
    parent_path       text        NOT NULL,
    name              text        NOT NULL,
    extension         text,
    language          text,
    role              text        CHECK (role IN ('SOURCE', 'TEST', 'CONFIG', 'BUILD', 'DOCS', 'ASSET', 'OTHER')),
    size_bytes        bigint      NOT NULL DEFAULT 0,
    child_count       integer,
    line_count        integer,
    loc               integer,
    sha256            char(64),
    encoding          text,
    is_binary         boolean     NOT NULL DEFAULT false,
    ignore_reason     text        CHECK (ignore_reason IN ('DEFAULT_RULE', 'GITIGNORE', 'TOO_LARGE', 'OUT_OF_FOCUS', 'BINARY')),
    is_ignored        boolean     GENERATED ALWAYS AS (ignore_reason IS NOT NULL) STORED,
    sensitive_reason  text,
    is_sensitive      boolean     GENERATED ALWAYS AS (sensitive_reason IS NOT NULL) STORED,
    masked_ranges     jsonb       NOT NULL DEFAULT '[]',
    parse_status      text        NOT NULL DEFAULT 'NOT_APPLICABLE'
                                  CHECK (parse_status IN ('PENDING', 'PARSED', 'PARTIAL', 'FAILED', 'TIMEOUT', 'SKIPPED', 'NOT_APPLICABLE')),
    analyzer_version  text,
    created_at        timestamptz NOT NULL DEFAULT now(),
    updated_at        timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT uq_project_file_path UNIQUE (project_id, path),
    CONSTRAINT ck_dir_fields CHECK (kind = 'FILE' OR (sha256 IS NULL AND role IS NULL))
);
CREATE INDEX ix_project_file_parent ON project_file (project_id, parent_path, kind, name);

CREATE TABLE processing_diagnostic (
    id          uuid PRIMARY KEY,
    project_id  uuid        NOT NULL REFERENCES project (id) ON DELETE CASCADE,
    job_id      uuid        REFERENCES job (id) ON DELETE SET NULL,
    file_id     uuid        REFERENCES project_file (id) ON DELETE CASCADE,
    stage       text        NOT NULL CHECK (stage IN ('EXTRACTING', 'SCANNING', 'ANALYZING', 'INDEXING')),
    severity    text        NOT NULL CHECK (severity IN ('INFO', 'WARNING', 'ERROR')),
    code        text        NOT NULL,
    message     text        NOT NULL CHECK (char_length(message) <= 500),
    line        integer,
    created_at  timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX ix_diagnostic_project_stage ON processing_diagnostic (project_id, stage);
CREATE INDEX ix_diagnostic_file ON processing_diagnostic (file_id);

-- Jobs outlive their project (DATABASE_DESIGN §11 note): a failed or cancelled import deletes its
-- project (FR-018) but the job keeps the failure reason for the user, so SET NULL, not CASCADE.
ALTER TABLE job ADD CONSTRAINT fk_job_project FOREIGN KEY (project_id) REFERENCES project (id) ON DELETE SET NULL;

-- Jobs also keep the fix hint of their failure (FR-018: "a human-readable reason with a suggested fix").
ALTER TABLE job ADD COLUMN error_hint text CHECK (char_length(error_hint) <= 500);
