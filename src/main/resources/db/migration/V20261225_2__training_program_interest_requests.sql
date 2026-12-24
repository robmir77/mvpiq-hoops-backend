-- Trainer/athlete interest requests for publicly published training programs.
-- Applying this migration is a separate Validation database operation.
BEGIN;

CREATE TABLE IF NOT EXISTS training_program_interest_requests (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    training_program_id UUID NOT NULL REFERENCES training_programs(id) ON DELETE CASCADE,
    trainer_user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    athlete_user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    message VARCHAR(1000),
    status VARCHAR(20) NOT NULL DEFAULT 'PENDING',
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    responded_at TIMESTAMPTZ,
    CONSTRAINT training_program_interest_status_ck
        CHECK (status IN ('PENDING', 'ACCEPTED', 'DECLINED', 'WITHDRAWN')),
    CONSTRAINT training_program_interest_distinct_users_ck
        CHECK (trainer_user_id <> athlete_user_id)
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_training_program_interest_pending
    ON training_program_interest_requests (training_program_id, athlete_user_id)
    WHERE status = 'PENDING';

CREATE INDEX IF NOT EXISTS idx_training_program_interest_trainer
    ON training_program_interest_requests (trainer_user_id, status, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_training_program_interest_athlete
    ON training_program_interest_requests (athlete_user_id, created_at DESC);

COMMIT;
