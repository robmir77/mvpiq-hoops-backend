CREATE TABLE trainer_profiles (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id UUID NOT NULL UNIQUE REFERENCES users(id) ON DELETE CASCADE,
    headline VARCHAR(120),
    bio TEXT,
    experience_years INTEGER CHECK (experience_years IS NULL OR experience_years BETWEEN 0 AND 60),
    specializations JSONB NOT NULL DEFAULT '[]'::jsonb,
    certification_summary VARCHAR(1000),
    methodology VARCHAR(2000),
    visibility VARCHAR(16) NOT NULL DEFAULT 'PRIVATE'
        CHECK (visibility IN ('PRIVATE', 'PUBLIC')),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_trainer_profiles_public
    ON trainer_profiles (visibility, user_id)
    WHERE visibility = 'PUBLIC';
