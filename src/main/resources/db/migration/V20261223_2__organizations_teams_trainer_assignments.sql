-- MVPiQ Hoops — Fase 1: organizzazioni, squadre e incarichi Trainer.
-- Additive migration; applicare esclusivamente su Neon Validation.
BEGIN;

CREATE TABLE IF NOT EXISTS organizations (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  name VARCHAR(150) NOT NULL,
  slug VARCHAR(180) NOT NULL UNIQUE,
  organization_type VARCHAR(30) NOT NULL DEFAULT 'OTHER'
    CHECK (organization_type IN ('CLUB','ACADEMY','SCHOOL','FEDERATION','OTHER')),
  status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE'
    CHECK (status IN ('ACTIVE','SUSPENDED','ARCHIVED')),
  created_by UUID REFERENCES users(id) ON DELETE SET NULL,
  created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS teams (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  organization_id UUID REFERENCES organizations(id) ON DELETE SET NULL,
  sport_id UUID NOT NULL REFERENCES sports(id) ON DELETE RESTRICT,
  name VARCHAR(120) NOT NULL,
  age_group VARCHAR(40),
  gender_category VARCHAR(30),
  status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE'
    CHECK (status IN ('ACTIVE','INACTIVE','ARCHIVED')),
  created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX IF NOT EXISTS idx_teams_org_sport ON teams(organization_id, sport_id);
CREATE INDEX IF NOT EXISTS idx_teams_sport_status ON teams(sport_id, status);

CREATE TABLE IF NOT EXISTS organization_memberships (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  organization_id UUID NOT NULL REFERENCES organizations(id) ON DELETE CASCADE,
  user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  membership_role VARCHAR(30) NOT NULL DEFAULT 'MEMBER',
  status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE'
    CHECK (status IN ('INVITED','ACTIVE','SUSPENDED','ENDED')),
  starts_at TIMESTAMPTZ,
  ends_at TIMESTAMPTZ,
  invited_by UUID REFERENCES users(id) ON DELETE SET NULL,
  created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
  CONSTRAINT organization_memberships_dates_ck
    CHECK (ends_at IS NULL OR starts_at IS NULL OR ends_at >= starts_at)
);
CREATE UNIQUE INDEX IF NOT EXISTS ux_org_membership_active
  ON organization_memberships(organization_id, user_id) WHERE status = 'ACTIVE';
CREATE INDEX IF NOT EXISTS idx_org_memberships_user_status
  ON organization_memberships(user_id, status);

CREATE TABLE IF NOT EXISTS team_memberships (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  team_id UUID NOT NULL REFERENCES teams(id) ON DELETE CASCADE,
  user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  membership_role VARCHAR(30) NOT NULL DEFAULT 'PLAYER',
  status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE'
    CHECK (status IN ('INVITED','ACTIVE','SUSPENDED','ENDED')),
  starts_at TIMESTAMPTZ,
  ends_at TIMESTAMPTZ,
  invited_by UUID REFERENCES users(id) ON DELETE SET NULL,
  created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
  CONSTRAINT team_memberships_dates_ck
    CHECK (ends_at IS NULL OR starts_at IS NULL OR ends_at >= starts_at)
);
CREATE UNIQUE INDEX IF NOT EXISTS ux_team_membership_active
  ON team_memberships(team_id, user_id) WHERE status = 'ACTIVE';
CREATE INDEX IF NOT EXISTS idx_team_memberships_user_status
  ON team_memberships(user_id, status);

CREATE TABLE IF NOT EXISTS trainer_athlete_assignments (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  trainer_user_id UUID NOT NULL REFERENCES users(id) ON DELETE RESTRICT,
  athlete_user_id UUID NOT NULL REFERENCES athlete_profiles(user_id) ON DELETE CASCADE,
  athlete_sport_profile_id UUID REFERENCES athlete_sport_profiles(id) ON DELETE SET NULL,
  organization_id UUID REFERENCES organizations(id) ON DELETE SET NULL,
  team_id UUID REFERENCES teams(id) ON DELETE SET NULL,
  status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE'
    CHECK (status IN ('PENDING','ACTIVE','PAUSED','ENDED','REVOKED')),
  starts_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
  ends_at TIMESTAMPTZ,
  assigned_by UUID REFERENCES users(id) ON DELETE SET NULL,
  notes TEXT,
  created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
  CONSTRAINT trainer_assignment_not_self_ck CHECK (trainer_user_id <> athlete_user_id),
  CONSTRAINT trainer_assignment_dates_ck CHECK (ends_at IS NULL OR ends_at >= starts_at)
);
CREATE INDEX IF NOT EXISTS idx_trainer_assignments_trainer_status
  ON trainer_athlete_assignments(trainer_user_id, status, starts_at DESC);
CREATE INDEX IF NOT EXISTS idx_trainer_assignments_athlete_status
  ON trainer_athlete_assignments(athlete_user_id, status, starts_at DESC);
CREATE INDEX IF NOT EXISTS idx_trainer_assignments_sport_profile
  ON trainer_athlete_assignments(athlete_sport_profile_id);
CREATE INDEX IF NOT EXISTS idx_trainer_assignments_team
  ON trainer_athlete_assignments(team_id);

COMMIT;
