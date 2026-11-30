-- Phase 8: quizzes, attempts, answers and their evaluations (DATABASE_DESIGN.md §8.1–8.6;
-- FR-091–FR-102). Planned as V070; Flyway runs with out-of-order=false, so it follows V065.

CREATE TABLE quiz (
    id                uuid        PRIMARY KEY,
    project_id        uuid        NOT NULL REFERENCES project (id) ON DELETE CASCADE,
    topic_id          uuid        REFERENCES topic (id) ON DELETE CASCADE,
    kind              text        NOT NULL CHECK (kind IN ('TOPIC', 'WEAK_AREAS')),
    status            text        NOT NULL CHECK (status IN ('GENERATING', 'READY', 'FAILED')),
    question_count    smallint,
    generator_model   text,
    verifier_model    text,
    prompt_version    integer,
    generation_job_id uuid        REFERENCES job (id) ON DELETE SET NULL,
    created_at        timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT ck_quiz_topic CHECK (kind <> 'TOPIC' OR topic_id IS NOT NULL)
);
CREATE INDEX ix_quiz_topic ON quiz (topic_id, created_at);
CREATE INDEX ix_quiz_project ON quiz (project_id, created_at);

CREATE TABLE quiz_question (
    id                 uuid        PRIMARY KEY,
    quiz_id            uuid        NOT NULL REFERENCES quiz (id) ON DELETE CASCADE,
    position           smallint    NOT NULL,
    type               text        NOT NULL CHECK (type IN ('MCQ', 'TRUE_FALSE', 'CODE_READING', 'EXPLANATION', 'SHORT_ANSWER', 'DEBUGGING')),
    difficulty         text        NOT NULL CHECK (difficulty IN ('BEGINNER', 'INTERMEDIATE', 'ADVANCED')),
    prompt             text        NOT NULL CHECK (char_length(prompt) <= 1000),
    options            text[]      CHECK (options IS NULL OR cardinality(options) = 4),
    expected_answer    jsonb       NOT NULL,
    rubric             jsonb,
    hint               text        CHECK (char_length(hint) <= 200),
    explanation        text        NOT NULL CHECK (char_length(explanation) <= 1500),
    excerpt_file_id    uuid        REFERENCES project_file (id) ON DELETE CASCADE,
    excerpt_start_line integer,
    excerpt_end_line   integer,
    mutation           jsonb,
    verification       jsonb,
    created_at         timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT uq_quiz_question_position UNIQUE (quiz_id, position),
    CONSTRAINT ck_quiz_question_excerpt CHECK (excerpt_file_id IS NULL OR (excerpt_start_line >= 1 AND excerpt_end_line >= excerpt_start_line))
);

CREATE TABLE quiz_question_concept (
    question_id uuid NOT NULL REFERENCES quiz_question (id) ON DELETE CASCADE,
    concept_key text NOT NULL,
    PRIMARY KEY (question_id, concept_key)
);

CREATE TABLE quiz_question_reference (
    id          uuid    PRIMARY KEY,
    question_id uuid    NOT NULL REFERENCES quiz_question (id) ON DELETE CASCADE,
    file_id     uuid    NOT NULL REFERENCES project_file (id) ON DELETE CASCADE,
    symbol_id   uuid    REFERENCES symbol (id) ON DELETE SET NULL,
    start_line  integer NOT NULL CHECK (start_line >= 1),
    end_line    integer NOT NULL CHECK (end_line >= start_line)
);
CREATE INDEX ix_quiz_question_reference_question ON quiz_question_reference (question_id);

CREATE TABLE quiz_attempt (
    id                uuid         PRIMARY KEY,
    quiz_id           uuid         NOT NULL REFERENCES quiz (id) ON DELETE CASCADE,
    user_id           uuid         NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
    status            text         NOT NULL CHECK (status IN ('IN_PROGRESS', 'GRADING', 'GRADED', 'PARTIALLY_PENDING')),
    objective_correct smallint,
    objective_total   smallint,
    score             numeric(4,3) CHECK (score BETWEEN 0 AND 1),
    started_at        timestamptz  NOT NULL DEFAULT now(),
    submitted_at      timestamptz,
    graded_at         timestamptz,
    grading_job_id    uuid         REFERENCES job (id) ON DELETE SET NULL
);
CREATE INDEX ix_quiz_attempt_quiz ON quiz_attempt (quiz_id, started_at);
-- At most one attempt in progress per quiz and learner (POST /attempts resumes it).
CREATE UNIQUE INDEX uq_quiz_attempt_in_progress ON quiz_attempt (quiz_id, user_id) WHERE status = 'IN_PROGRESS';

CREATE TABLE answer_evaluation (
    id                 uuid         PRIMARY KEY,
    answer_id          uuid         NOT NULL,
    grader_type        text         NOT NULL CHECK (grader_type IN ('DETERMINISTIC', 'LLM')),
    model              text,
    prompt_version     integer,
    seed               integer,
    is_second_opinion  boolean      NOT NULL DEFAULT false,
    outcome            text         NOT NULL CHECK (outcome IN ('OK', 'INVALID_OUTPUT', 'TIMEOUT', 'UNAVAILABLE')),
    criteria           jsonb,
    raw_score          numeric(4,3),
    discrete_score     numeric(2,1) CHECK (discrete_score IN (0, 0.5, 1)),
    feedback           jsonb,
    misconception      text         CHECK (char_length(misconception) <= 240),
    created_at         timestamptz  NOT NULL DEFAULT now()
);

CREATE TABLE quiz_answer (
    id                  uuid         PRIMARY KEY,
    attempt_id          uuid         NOT NULL REFERENCES quiz_attempt (id) ON DELETE CASCADE,
    question_id         uuid         NOT NULL REFERENCES quiz_question (id) ON DELETE CASCADE,
    answer              jsonb,
    hint_used           boolean      NOT NULL DEFAULT false,
    status              text         NOT NULL CHECK (status IN ('UNANSWERED', 'GRADED', 'PENDING')),
    score               numeric(2,1) CHECK (score IN (0, 0.5, 1)),
    confidence          text         CHECK (confidence IN ('HIGH', 'MEDIUM', 'LOW')),
    final_evaluation_id uuid         REFERENCES answer_evaluation (id) ON DELETE SET NULL DEFERRABLE INITIALLY DEFERRED,
    disputed            boolean      NOT NULL DEFAULT false,
    dispute_reason      text         CHECK (char_length(dispute_reason) <= 500),
    disputed_at         timestamptz,
    updated_at          timestamptz  NOT NULL DEFAULT now(),
    CONSTRAINT uq_quiz_answer UNIQUE (attempt_id, question_id)
);
ALTER TABLE answer_evaluation
    ADD CONSTRAINT fk_answer_evaluation_answer FOREIGN KEY (answer_id) REFERENCES quiz_answer (id) ON DELETE CASCADE;
CREATE INDEX ix_answer_evaluation_answer ON answer_evaluation (answer_id, created_at);
