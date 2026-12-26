CREATE TABLE IF NOT EXISTS ai_training_scheduled_sessions (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    training_program_id UUID NOT NULL REFERENCES training_programs(id) ON DELETE CASCADE,
    athlete_user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    week_number INTEGER NOT NULL CHECK (week_number BETWEEN 1 AND 12),
    session_number INTEGER NOT NULL CHECK (session_number BETWEEN 1 AND 7),
    title VARCHAR(200) NOT NULL,
    exercises JSONB NOT NULL DEFAULT '[]'::jsonb,
    planned_duration_minutes INTEGER,
    scheduled_at TIMESTAMPTZ NOT NULL,
    original_scheduled_at TIMESTAMPTZ NOT NULL,
    time_zone_id VARCHAR(80) NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'PLANNED'
        CHECK (status IN ('PLANNED', 'IN_PROGRESS', 'COMPLETED', 'SKIPPED')),
    reschedule_count INTEGER NOT NULL DEFAULT 0 CHECK (reschedule_count >= 0),
    started_at TIMESTAMPTZ,
    completed_at TIMESTAMPTZ,
    actual_duration_minutes INTEGER CHECK (actual_duration_minutes IS NULL OR actual_duration_minutes BETWEEN 1 AND 600),
    perceived_effort SMALLINT CHECK (perceived_effort IS NULL OR perceived_effort BETWEEN 1 AND 10),
    athlete_notes TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_ai_training_session_occurrence UNIQUE (training_program_id, week_number, session_number)
);
CREATE INDEX IF NOT EXISTS idx_ai_training_sessions_athlete_schedule
    ON ai_training_scheduled_sessions (athlete_user_id, scheduled_at);
CREATE INDEX IF NOT EXISTS idx_ai_training_sessions_due
    ON ai_training_scheduled_sessions (status, scheduled_at);
