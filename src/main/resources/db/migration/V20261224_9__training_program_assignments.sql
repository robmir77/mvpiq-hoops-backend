CREATE TABLE IF NOT EXISTS training_program_assignments (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    training_program_id UUID NOT NULL REFERENCES training_programs(id) ON DELETE CASCADE,
    trainer_user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    athlete_user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    status VARCHAR(20) NOT NULL DEFAULT 'ASSIGNED',
    starts_at TIMESTAMPTZ,
    target_end_at TIMESTAMPTZ,
    completed_at TIMESTAMPTZ,
    notes TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT training_program_assignments_status_ck
        CHECK (status IN ('ASSIGNED', 'IN_PROGRESS', 'COMPLETED', 'CANCELLED')),
    CONSTRAINT training_program_assignments_distinct_users_ck
        CHECK (trainer_user_id <> athlete_user_id),
    CONSTRAINT training_program_assignments_date_range_ck
        CHECK (starts_at IS NULL OR target_end_at IS NULL OR target_end_at >= starts_at)
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_training_program_assignments_active
    ON training_program_assignments (training_program_id, athlete_user_id)
    WHERE status IN ('ASSIGNED', 'IN_PROGRESS');

CREATE INDEX IF NOT EXISTS idx_training_program_assignments_trainer_status
    ON training_program_assignments (trainer_user_id, status, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_training_program_assignments_athlete_status
    ON training_program_assignments (athlete_user_id, status, starts_at);
