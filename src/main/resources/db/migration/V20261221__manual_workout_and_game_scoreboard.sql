-- Additive schema for manual sessions, shot value and editable four-period scoreboards.
ALTER TABLE public.workout_sessions ADD COLUMN IF NOT EXISTS session_type VARCHAR(16) NOT NULL DEFAULT 'CAMERA';
ALTER TABLE public.workout_sessions ALTER COLUMN camera_mode DROP NOT NULL, ALTER COLUMN court_type DROP NOT NULL;
ALTER TABLE public.shot_events ADD COLUMN IF NOT EXISTS shot_value INTEGER;
ALTER TABLE public.shot_events ADD CONSTRAINT chk_shot_events_shot_value CHECK (shot_value IS NULL OR shot_value IN (2,3));
CREATE TABLE IF NOT EXISTS public.game_matches (
 id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
 player_id UUID NOT NULL REFERENCES public.players(id) ON DELETE CASCADE,
 home_team VARCHAR(100) NOT NULL, away_team VARCHAR(100) NOT NULL,
 home_score INTEGER NOT NULL DEFAULT 0 CHECK(home_score>=0), away_score INTEGER NOT NULL DEFAULT 0 CHECK(away_score>=0),
 period INTEGER NOT NULL DEFAULT 1 CHECK(period BETWEEN 1 AND 4),
 period_seconds INTEGER NOT NULL DEFAULT 600 CHECK(period_seconds BETWEEN 60 AND 3600),
 remaining_seconds INTEGER NOT NULL DEFAULT 600 CHECK(remaining_seconds>=0),
 clock_running BOOLEAN NOT NULL DEFAULT FALSE, clock_started_at TIMESTAMPTZ,
 home_fouls_q1 INTEGER NOT NULL DEFAULT 0, home_fouls_q2 INTEGER NOT NULL DEFAULT 0, home_fouls_q3 INTEGER NOT NULL DEFAULT 0, home_fouls_q4 INTEGER NOT NULL DEFAULT 0,
 away_fouls_q1 INTEGER NOT NULL DEFAULT 0, away_fouls_q2 INTEGER NOT NULL DEFAULT 0, away_fouls_q3 INTEGER NOT NULL DEFAULT 0, away_fouls_q4 INTEGER NOT NULL DEFAULT 0,
 status VARCHAR(20) NOT NULL DEFAULT 'IN_PROGRESS', created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(), updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX IF NOT EXISTS idx_game_matches_player_created ON public.game_matches(player_id,created_at DESC);