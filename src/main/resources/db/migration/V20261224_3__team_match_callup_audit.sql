CREATE TABLE team_match_callup_audits (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    callup_id UUID NOT NULL REFERENCES team_match_callups(id) ON DELETE CASCADE,
    actor_id UUID REFERENCES users(id),
    event_type VARCHAR(40) NOT NULL,
    previous_status VARCHAR(20),
    new_status VARCHAR(20),
    details TEXT NOT NULL DEFAULT '{}',
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX idx_team_match_callup_audits_callup_created
    ON team_match_callup_audits(callup_id, created_at DESC);
