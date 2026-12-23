CREATE TABLE team_matches (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    team_id UUID NOT NULL REFERENCES teams(id) ON DELETE CASCADE,
    created_by UUID NOT NULL REFERENCES users(id),
    opponent_name VARCHAR(120) NOT NULL,
    starts_at TIMESTAMPTZ NOT NULL,
    ends_at TIMESTAMPTZ,
    venue_name VARCHAR(180),
    competition_name VARCHAR(120),
    home_away VARCHAR(12) NOT NULL DEFAULT 'HOME'
        CHECK (home_away IN ('HOME', 'AWAY', 'NEUTRAL')),
    status VARCHAR(20) NOT NULL DEFAULT 'SCHEDULED'
        CHECK (status IN ('SCHEDULED', 'CONFIRMED', 'POSTPONED', 'CANCELLED', 'COMPLETED')),
    notes TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    deleted_at TIMESTAMPTZ,
    CONSTRAINT team_matches_ends_after_start CHECK (ends_at IS NULL OR ends_at > starts_at)
);

CREATE INDEX idx_team_matches_team_starts_at
    ON team_matches(team_id, starts_at)
    WHERE deleted_at IS NULL;

CREATE INDEX idx_team_matches_status
    ON team_matches(status)
    WHERE deleted_at IS NULL;
