CREATE TABLE scout_profiles (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id UUID NOT NULL UNIQUE REFERENCES users(id) ON DELETE CASCADE,
    headline VARCHAR(120),
    bio TEXT,
    experience_years INTEGER CHECK (experience_years IS NULL OR experience_years BETWEEN 0 AND 60),
    organization_name VARCHAR(160),
    specializations JSONB NOT NULL DEFAULT '[]'::jsonb,
    competition_levels JSONB NOT NULL DEFAULT '[]'::jsonb,
    geographic_areas JSONB NOT NULL DEFAULT '[]'::jsonb,
    visibility VARCHAR(16) NOT NULL DEFAULT 'PRIVATE'
        CHECK (visibility IN ('PRIVATE', 'PUBLIC')),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_scout_profiles_public
    ON scout_profiles (visibility, user_id)
    WHERE visibility = 'PUBLIC';
