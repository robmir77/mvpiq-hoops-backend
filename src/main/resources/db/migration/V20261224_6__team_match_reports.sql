CREATE TABLE team_match_reports (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    team_match_id UUID NOT NULL UNIQUE REFERENCES team_matches(id) ON DELETE CASCADE,
    team_id UUID NOT NULL REFERENCES teams(id) ON DELETE CASCADE,
    created_by UUID NOT NULL REFERENCES users(id),
    submitted_by UUID REFERENCES users(id),
    confirmed_by UUID REFERENCES users(id),
    status VARCHAR(20) NOT NULL DEFAULT 'DRAFT'
        CHECK (status IN ('DRAFT', 'SUBMITTED', 'CONFIRMED')),
    home_score INTEGER CHECK (home_score IS NULL OR home_score >= 0),
    away_score INTEGER CHECK (away_score IS NULL OR away_score >= 0),
    period_scores JSONB NOT NULL DEFAULT '[]'::jsonb,
    statistics JSONB NOT NULL DEFAULT '{}'::jsonb,
    notes TEXT,
    official_report_url VARCHAR(1000),
    submitted_at TIMESTAMPTZ,
    confirmed_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT team_match_reports_scores_pair CHECK (
        (home_score IS NULL AND away_score IS NULL) OR
        (home_score IS NOT NULL AND away_score IS NOT NULL)
    ),
    CONSTRAINT team_match_reports_period_array CHECK (jsonb_typeof(period_scores) = 'array'),
    CONSTRAINT team_match_reports_statistics_object CHECK (jsonb_typeof(statistics) = 'object')
);
CREATE INDEX idx_team_match_reports_team_status ON team_match_reports(team_id, status);