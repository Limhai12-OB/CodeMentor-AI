-- Phase 9: learning history, study sessions and mastery (DATABASE_DESIGN.md §8.7, §8.8, §8.10).
-- topic_progress (§8.9) already exists since V061.

-- §8.7 Study sessions: updated in place, at most one open session per learner and project.
CREATE TABLE learning_session (
    id                uuid        PRIMARY KEY,
    user_id           uuid        NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
    project_id        uuid        NOT NULL REFERENCES project (id) ON DELETE CASCADE,
    started_at        timestamptz NOT NULL,
    last_activity_at  timestamptz NOT NULL,
    ended_at          timestamptz,
    active_seconds    integer     NOT NULL DEFAULT 0 CHECK (active_seconds >= 0),
    event_count       integer     NOT NULL DEFAULT 0 CHECK (event_count >= 0),
    CHECK (ended_at IS NULL OR ended_at >= started_at)
);
CREATE UNIQUE INDEX uq_ls_open ON learning_session (user_id, project_id) WHERE ended_at IS NULL;
CREATE INDEX ix_ls_project_started ON learning_session (project_id, user_id, started_at DESC);

-- §8.8 Append-only learning history (FR-111). ref_id is polymorphic (no FK) so history survives
-- regeneration of lessons, quizzes and paths.
CREATE TABLE learning_event (
    id          uuid        PRIMARY KEY,
    project_id  uuid        NOT NULL REFERENCES project (id) ON DELETE CASCADE,
    user_id     uuid        NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
    session_id  uuid        REFERENCES learning_session (id) ON DELETE SET NULL,
    type        text        NOT NULL CHECK (type IN ('LESSON_OPENED', 'LESSON_COMPLETED', 'EXPLANATION_REQUESTED',
                                                     'QUIZ_ATTEMPTED', 'TOPIC_STATUS_CHANGED', 'PATH_GENERATED',
                                                     'HINT_USED', 'ANSWER_DISPUTED')),
    ref_type    text        NOT NULL,
    ref_id      uuid        NOT NULL,
    topic_id    uuid        REFERENCES topic (id) ON DELETE SET NULL,
    payload     jsonb       NOT NULL DEFAULT '{}' CHECK (octet_length(payload::text) <= 2048),
    created_at  timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX ix_le_project_created ON learning_event (project_id, user_id, created_at DESC, id DESC);
CREATE INDEX ix_le_type ON learning_event (project_id, type, created_at DESC);

-- §8.10 Current mastery estimate per concept (FR-114/115), recomputed from evaluations.
CREATE TABLE concept_mastery (
    project_id          uuid          NOT NULL REFERENCES project (id) ON DELETE CASCADE,
    user_id             uuid          NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
    concept_key         text          NOT NULL,
    score               numeric(4, 3) CHECK (score IS NULL OR score BETWEEN 0 AND 1),
    weight_sum          numeric(7, 3) NOT NULL DEFAULT 0 CHECK (weight_sum >= 0),
    evidence_count      integer       NOT NULL DEFAULT 0 CHECK (evidence_count >= 0),
    ai_evaluated_count  integer       NOT NULL DEFAULT 0 CHECK (ai_evaluated_count >= 0),
    band                text          NOT NULL CHECK (band IN ('NOT_ENOUGH_DATA', 'NEEDS_REVIEW', 'DEVELOPING', 'STRONG')),
    last_evidence_at    timestamptz,
    updated_at          timestamptz   NOT NULL DEFAULT now(),
    PRIMARY KEY (project_id, user_id, concept_key)
);
