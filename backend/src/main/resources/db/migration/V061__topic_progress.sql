-- Phase 5: current status per topic per learner (DATABASE_DESIGN.md §8.9, FR-058). No row = NOT_STARTED.
CREATE TABLE topic_progress (
    topic_id          uuid        NOT NULL REFERENCES topic (id) ON DELETE CASCADE,
    user_id           uuid        NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
    status            text        NOT NULL CHECK (status IN ('NOT_STARTED', 'IN_PROGRESS', 'COMPLETED', 'SKIPPED')),
    source            text        NOT NULL CHECK (source IN ('AUTO', 'MANUAL')),
    first_opened_at   timestamptz,
    completed_at      timestamptz,
    last_activity_at  timestamptz,
    updated_at        timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (topic_id, user_id)
);
