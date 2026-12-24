CREATE TABLE IF NOT EXISTS training_assignment_sessions (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    assignment_id UUID NOT NULL REFERENCES training_program_assignments(id) ON DELETE CASCADE,
    week_number INTEGER NOT NULL DEFAULT 1,
    session_number INTEGER NOT NULL DEFAULT 1,
    title VARCHAR(200) NOT NULL,
    scheduled_at TIMESTAMPTZ NOT NULL,
    planned_duration_minutes INTEGER,
    exercises JSONB NOT NULL DEFAULT '[]'::jsonb,
    status VARCHAR(20) NOT NULL DEFAULT 'PLANNED',
    started_at TIMESTAMPTZ,
    completed_at TIMESTAMPTZ,
    actual_duration_minutes INTEGER,
    perceived_effort SMALLINT,
    athlete_notes TEXT,
    trainer_notes TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT training_assignment_sessions_status_ck
        CHECK (status IN ('PLANNED', 'IN_PROGRESS', 'COMPLETED', 'CANCELLED')),
    CONSTRAINT training_assignment_sessions_week_ck CHECK (week_number > 0),
    CONSTRAINT training_assignment_sessions_number_ck CHECK (session_number > 0),
    CONSTRAINT training_assignment_sessions_planned_duration_ck
        CHECK (planned_duration_minutes IS NULL OR planned_duration_minutes BETWEEN 1 AND 1440),
    CONSTRAINT training_assignment_sessions_actual_duration_ck
        CHECK (actual_duration_minutes IS NULL OR actual_duration_minutes BETWEEN 1 AND 1440),
    CONSTRAINT training_assignment_sessions_effort_ck
        CHECK (perceived_effort IS NULL OR perceived_effort BETWEEN 1 AND 10)
);

CREATE INDEX IF NOT EXISTS idx_training_assignment_sessions_assignment_date
    ON training_assignment_sessions (assignment_id, scheduled_at, week_number, session_number);

CREATE INDEX IF NOT EXISTS idx_training_assignment_sessions_status_date
    ON training_assignment_sessions (status, scheduled_at);