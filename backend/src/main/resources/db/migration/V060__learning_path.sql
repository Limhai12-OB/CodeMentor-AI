-- Phase 5: learner profile, concept candidates, learning paths (DATABASE_DESIGN.md §7.1–7.6).

CREATE TABLE learner_profile (
    project_id   uuid        NOT NULL REFERENCES project (id) ON DELETE CASCADE,
    user_id      uuid        NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
    level        text        NOT NULL CHECK (level IN ('BEGINNER', 'INTERMEDIATE', 'ADVANCED')),
    goal         text        CHECK (char_length(goal) <= 300),
    focus_paths  text[]      NOT NULL DEFAULT '{}',
    created_at   timestamptz NOT NULL DEFAULT now(),
    updated_at   timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (project_id, user_id)
);

CREATE TABLE learner_familiarity (
    project_id       uuid NOT NULL,
    user_id          uuid NOT NULL,
    technology_name  text NOT NULL CHECK (char_length(technology_name) <= 100),
    rating           text NOT NULL CHECK (rating IN ('NONE', 'BASIC', 'COMFORTABLE')),
    PRIMARY KEY (project_id, user_id, technology_name),
    FOREIGN KEY (project_id, user_id) REFERENCES learner_profile (project_id, user_id) ON DELETE CASCADE
);

CREATE TABLE concept_candidate (
    id                 uuid PRIMARY KEY,
    project_id         uuid NOT NULL REFERENCES project (id) ON DELETE CASCADE,
    concept_key        text NOT NULL,
    label              text NOT NULL,
    rule_id            text NOT NULL,
    catalogue_version  text NOT NULL,
    difficulty_prior   text NOT NULL CHECK (difficulty_prior IN ('BEGINNER', 'INTERMEDIATE', 'ADVANCED')),
    weight             real NOT NULL,
    CONSTRAINT uq_concept_candidate UNIQUE (project_id, concept_key)
);

CREATE TABLE concept_candidate_anchor (
    id            uuid PRIMARY KEY,
    candidate_id  uuid     NOT NULL REFERENCES concept_candidate (id) ON DELETE CASCADE,
    file_id       uuid     NOT NULL REFERENCES project_file (id) ON DELETE CASCADE,
    symbol_id     uuid     REFERENCES symbol (id) ON DELETE SET NULL,
    start_line    integer  NOT NULL,
    end_line      integer  NOT NULL,
    rank          smallint NOT NULL,
    llm_ref       text     NOT NULL,
    CONSTRAINT ck_candidate_anchor_lines CHECK (start_line >= 1 AND end_line >= start_line)
);
CREATE INDEX ix_candidate_anchor_candidate ON concept_candidate_anchor (candidate_id);

CREATE TABLE learning_path (
    id                 uuid PRIMARY KEY,
    project_id         uuid        NOT NULL REFERENCES project (id) ON DELETE CASCADE,
    user_id            uuid        NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
    status             text        NOT NULL CHECK (status IN ('GENERATING', 'ACTIVE', 'ARCHIVED', 'FAILED')),
    goal               text        CHECK (char_length(goal) <= 300),
    profile_snapshot   jsonb       NOT NULL,
    model              text,
    prompt_version     integer,
    generation_job_id  uuid        REFERENCES job (id) ON DELETE SET NULL,
    created_at         timestamptz NOT NULL DEFAULT now(),
    activated_at       timestamptz,
    archived_at        timestamptz
);
CREATE UNIQUE INDEX uq_learning_path_active ON learning_path (project_id, user_id) WHERE status = 'ACTIVE';
CREATE INDEX ix_learning_path_project ON learning_path (project_id, user_id, created_at DESC);

CREATE TABLE learning_module (
    id        uuid PRIMARY KEY,
    path_id   uuid     NOT NULL REFERENCES learning_path (id) ON DELETE CASCADE,
    position  smallint NOT NULL,
    title     text     NOT NULL CHECK (char_length(title) <= 80),
    summary   text     CHECK (char_length(summary) <= 300),
    CONSTRAINT uq_learning_module_position UNIQUE (path_id, position) DEFERRABLE INITIALLY DEFERRED
);

CREATE TABLE topic (
    id                   uuid PRIMARY KEY,
    module_id            uuid        NOT NULL REFERENCES learning_module (id) ON DELETE CASCADE,
    path_id              uuid        NOT NULL REFERENCES learning_path (id) ON DELETE CASCADE,
    position             smallint    NOT NULL,
    title                text        NOT NULL CHECK (char_length(title) <= 120),
    description          text        CHECK (char_length(description) <= 300),
    objectives           text[]      NOT NULL CHECK (cardinality(objectives) BETWEEN 1 AND 6),
    difficulty           text        NOT NULL CHECK (difficulty IN ('BEGINNER', 'INTERMEDIATE', 'ADVANCED')),
    est_minutes          smallint    NOT NULL CHECK (est_minutes BETWEEN 5 AND 40),
    primary_concept_key  text        NOT NULL,
    optional             boolean     NOT NULL DEFAULT false,
    general_concept      boolean     NOT NULL DEFAULT false,
    created_at           timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT uq_topic_position UNIQUE (module_id, position) DEFERRABLE INITIALLY DEFERRED
);
CREATE INDEX ix_topic_path ON topic (path_id);

CREATE TABLE topic_concept (
    topic_id     uuid NOT NULL REFERENCES topic (id) ON DELETE CASCADE,
    concept_key  text NOT NULL,
    PRIMARY KEY (topic_id, concept_key)
);

CREATE TABLE topic_prerequisite (
    topic_id               uuid NOT NULL REFERENCES topic (id) ON DELETE CASCADE,
    prerequisite_topic_id  uuid NOT NULL REFERENCES topic (id) ON DELETE CASCADE,
    PRIMARY KEY (topic_id, prerequisite_topic_id),
    CONSTRAINT ck_topic_prerequisite_self CHECK (topic_id <> prerequisite_topic_id)
);
CREATE INDEX ix_topic_prerequisite_prereq ON topic_prerequisite (prerequisite_topic_id);

-- Prerequisites stay within one path (acyclicity is enforced by the generator, FR-056).
CREATE FUNCTION topic_prereq_same_path() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF (SELECT path_id FROM topic WHERE id = NEW.topic_id)
       IS DISTINCT FROM (SELECT path_id FROM topic WHERE id = NEW.prerequisite_topic_id) THEN
        RAISE EXCEPTION 'topic prerequisite must belong to the same learning path';
    END IF;
    RETURN NEW;
END;
$$;
CREATE CONSTRAINT TRIGGER trg_topic_prereq_same_path
    AFTER INSERT OR UPDATE ON topic_prerequisite
    DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW EXECUTE FUNCTION topic_prereq_same_path();

CREATE TABLE topic_anchor (
    id                     uuid PRIMARY KEY,
    topic_id               uuid     NOT NULL REFERENCES topic (id) ON DELETE CASCADE,
    position               smallint NOT NULL,
    file_id                uuid     NOT NULL REFERENCES project_file (id) ON DELETE CASCADE,
    symbol_id              uuid     REFERENCES symbol (id) ON DELETE SET NULL,
    symbol_qualified_name  text,
    start_line             integer  NOT NULL,
    end_line               integer  NOT NULL,
    note                   text     CHECK (char_length(note) <= 200),
    CONSTRAINT ck_topic_anchor_lines CHECK (start_line >= 1 AND end_line >= start_line)
);
CREATE INDEX ix_topic_anchor_topic ON topic_anchor (topic_id);
