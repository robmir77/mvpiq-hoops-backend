CREATE TABLE team_match_report_events (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    report_id UUID NOT NULL REFERENCES team_match_reports(id) ON DELETE CASCADE,
    actor_id UUID NOT NULL REFERENCES users(id),
    event_type VARCHAR(30) NOT NULL CHECK (event_type IN ('CREATED','UPDATED','SUBMITTED','CONFIRMED')),
    details VARCHAR(1000),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX idx_team_match_report_events_report_created
    ON team_match_report_events(report_id, created_at);