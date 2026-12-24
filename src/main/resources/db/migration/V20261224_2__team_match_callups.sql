CREATE TABLE team_match_callups (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    team_match_id UUID NOT NULL UNIQUE REFERENCES team_matches(id) ON DELETE CASCADE,
    team_id UUID NOT NULL REFERENCES teams(id) ON DELETE CASCADE,
    created_by UUID NOT NULL REFERENCES users(id),
    published_by UUID REFERENCES users(id),
    status VARCHAR(20) NOT NULL DEFAULT 'DRAFT'
        CHECK (status IN ('DRAFT', 'PUBLISHED', 'CANCELLED')),
    notes TEXT,
    published_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_team_match_callups_team_status
    ON team_match_callups(team_id, status);

CREATE TABLE team_match_callup_players (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    callup_id UUID NOT NULL REFERENCES team_match_callups(id) ON DELETE CASCADE,
    team_membership_id UUID NOT NULL REFERENCES team_memberships(id),
    lineup_role VARCHAR(20) NOT NULL DEFAULT 'UNASSIGNED'
        CHECK (lineup_role IN ('UNASSIGNED', 'STARTER', 'SUBSTITUTE')),
    response_status VARCHAR(20) NOT NULL DEFAULT 'PENDING'
        CHECK (response_status IN ('PENDING', 'AVAILABLE', 'UNAVAILABLE')),
    response_note VARCHAR(500),
    responded_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_callup_player_membership UNIQUE (callup_id, team_membership_id)
);

CREATE INDEX idx_team_match_callup_players_membership
    ON team_match_callup_players(team_membership_id, response_status);
