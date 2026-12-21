-- Add physical camera configuration to workout sessions.
-- Nullable columns preserve compatibility with existing sessions.

ALTER TABLE public.workout_sessions
    ADD COLUMN IF NOT EXISTS camera_position VARCHAR(10);

ALTER TABLE public.workout_sessions
    ADD COLUMN IF NOT EXISTS camera_device_id VARCHAR(255);

-- Only allow known camera positions when a value is supplied.
ALTER TABLE public.workout_sessions
    ADD CONSTRAINT chk_workout_sessions_camera_position
    CHECK (
        camera_position IS NULL
        OR camera_position IN ('back', 'front')
    );
