ALTER TABLE ai_training_scheduled_sessions
    ADD COLUMN IF NOT EXISTS completed_exercise_ids JSONB NOT NULL DEFAULT '[]'::jsonb;
