ALTER TABLE training_programs
    ADD COLUMN IF NOT EXISTS is_active BOOLEAN NOT NULL DEFAULT TRUE;

-- Incomplete/failed generation records must never reserve the active slot.
UPDATE training_programs
SET is_active = FALSE
WHERE generated_by_ai = TRUE AND generation_status <> 'COMPLETED';

-- Keep only the newest completed AI plan active for each athlete when upgrading existing data.
WITH ranked_programs AS (
    SELECT id,
           ROW_NUMBER() OVER (
               PARTITION BY owner_id
               ORDER BY generated_at DESC NULLS LAST, created_at DESC NULLS LAST, id DESC
           ) AS position
    FROM training_programs
    WHERE generated_by_ai = TRUE
      AND generation_status = 'COMPLETED'
      AND owner_id IS NOT NULL
)
UPDATE training_programs program
SET is_active = (ranked_programs.position = 1)
FROM ranked_programs
WHERE program.id = ranked_programs.id;

CREATE UNIQUE INDEX IF NOT EXISTS uq_training_programs_one_active_ai_per_owner
    ON training_programs (owner_id)
    WHERE generated_by_ai = TRUE AND is_active = TRUE AND owner_id IS NOT NULL;

ALTER TABLE ai_training_scheduled_sessions
    DROP CONSTRAINT IF EXISTS ai_training_scheduled_sessions_status_check;

ALTER TABLE ai_training_scheduled_sessions
    ADD CONSTRAINT ai_training_scheduled_sessions_status_check
    CHECK (status IN ('PLANNED', 'IN_PROGRESS', 'COMPLETED', 'SKIPPED', 'CANCELLED'));

-- Remove stale future occurrences from legacy plans that are no longer the active version.
UPDATE ai_training_scheduled_sessions session
SET status = 'CANCELLED'
FROM training_programs program
WHERE session.training_program_id = program.id
  AND program.generated_by_ai = TRUE
  AND program.is_active = FALSE
  AND session.status = 'PLANNED';

CREATE INDEX IF NOT EXISTS idx_ai_training_sessions_active_program
    ON ai_training_scheduled_sessions (training_program_id, status);
