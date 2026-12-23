-- MVPiQ Hoops — Fase 1: fondazione dossier atleta multi-sport.
-- Additive migration. Target esclusivo: Neon Validation.
-- Applicazione manuale: il backend non dispone di un migration runner automatico.
-- Non elimina né rinomina le tabelle legacy users/players/player_position_metadata/player_positions.

BEGIN;

CREATE TABLE IF NOT EXISTS sports (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  code VARCHAR(50) NOT NULL UNIQUE,
  name VARCHAR(100) NOT NULL,
  sport_type VARCHAR(20) NOT NULL DEFAULT 'TEAM'
    CHECK (sport_type IN ('TEAM', 'INDIVIDUAL', 'MIXED')),
  is_active BOOLEAN NOT NULL DEFAULT TRUE,
  sort_order INTEGER NOT NULL DEFAULT 0,
  created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS athlete_profiles (
  user_id UUID PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
  status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE'
    CHECK (status IN ('ACTIVE', 'SUSPENDED', 'ARCHIVED')),
  created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS athlete_sport_profiles (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  athlete_user_id UUID NOT NULL REFERENCES athlete_profiles(user_id) ON DELETE CASCADE,
  sport_id UUID NOT NULL REFERENCES sports(id) ON DELETE RESTRICT,
  status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE'
    CHECK (status IN ('ACTIVE', 'PAUSED', 'INACTIVE', 'ARCHIVED')),
  level VARCHAR(50),
  is_primary BOOLEAN NOT NULL DEFAULT FALSE,
  started_on DATE,
  ended_on DATE,
  created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
  CONSTRAINT athlete_sport_profiles_dates_ck
    CHECK (ended_on IS NULL OR started_on IS NULL OR ended_on >= started_on),
  CONSTRAINT athlete_sport_profiles_athlete_sport_key UNIQUE (athlete_user_id, sport_id)
);

CREATE TABLE IF NOT EXISTS sport_positions (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  sport_id UUID NOT NULL REFERENCES sports(id) ON DELETE CASCADE,
  code VARCHAR(50) NOT NULL,
  label VARCHAR(100) NOT NULL,
  description TEXT,
  category VARCHAR(50),
  is_active BOOLEAN NOT NULL DEFAULT TRUE,
  sort_order INTEGER NOT NULL DEFAULT 0,
  created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
  CONSTRAINT sport_positions_sport_code_key UNIQUE (sport_id, code)
);

CREATE TABLE IF NOT EXISTS athlete_sport_positions (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  athlete_sport_profile_id UUID NOT NULL REFERENCES athlete_sport_profiles(id) ON DELETE CASCADE,
  sport_position_id UUID NOT NULL REFERENCES sport_positions(id) ON DELETE RESTRICT,
  is_primary BOOLEAN NOT NULL DEFAULT FALSE,
  created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
  CONSTRAINT athlete_sport_positions_profile_position_key UNIQUE (athlete_sport_profile_id, sport_position_id)
);

CREATE UNIQUE INDEX IF NOT EXISTS ux_athlete_sport_profiles_one_primary
  ON athlete_sport_profiles(athlete_user_id) WHERE is_primary = TRUE;
CREATE INDEX IF NOT EXISTS idx_athlete_sport_profiles_sport
  ON athlete_sport_profiles(sport_id, status);
CREATE UNIQUE INDEX IF NOT EXISTS ux_athlete_sport_positions_one_primary
  ON athlete_sport_positions(athlete_sport_profile_id) WHERE is_primary = TRUE;
CREATE INDEX IF NOT EXISTS idx_athlete_sport_positions_position
  ON athlete_sport_positions(sport_position_id);

-- Basket come primo catalogo. Il codice tecnico resta indipendente dalle etichette UI.
INSERT INTO sports (code, name, sport_type, is_active, sort_order)
VALUES ('BASKETBALL', 'Basketball', 'TEAM', TRUE, 1)
ON CONFLICT (code) DO NOTHING;

-- Dossier radice per ogni Player legacy; i dati personali restano in users/players.
INSERT INTO athlete_profiles (user_id, status, created_at, updated_at)
SELECT p.id, 'ACTIVE', COALESCE(p.created_at, NOW()), COALESCE(p.updated_at, NOW())
FROM players p
ON CONFLICT (user_id) DO NOTHING;

-- Un profilo basket per ogni Player esistente, mantenendo il livello competitivo.
INSERT INTO athlete_sport_profiles
  (athlete_user_id, sport_id, status, level, is_primary, created_at, updated_at)
SELECT p.id, s.id, 'ACTIVE', p.level, TRUE,
       COALESCE(p.created_at, NOW()), COALESCE(p.updated_at, NOW())
FROM players p
JOIN sports s ON s.code = 'BASKETBALL'
ON CONFLICT (athlete_user_id, sport_id) DO NOTHING;

-- Copia le posizioni legacy nel catalogo specifico del basket, senza cambiare gli ID legacy.
INSERT INTO sport_positions
  (sport_id, code, label, description, category, is_active, sort_order, created_at)
SELECT s.id, ppm.code, ppm.label, ppm.description, ppm.category,
       ppm.is_active, ppm.sort_order, COALESCE(ppm.created_at, NOW())
FROM player_position_metadata ppm
JOIN sports s ON s.code = 'BASKETBALL'
ON CONFLICT (sport_id, code) DO NOTHING;

-- Backfill delle posizioni assegnate, preservando il flag primary.
INSERT INTO athlete_sport_positions
  (athlete_sport_profile_id, sport_position_id, is_primary, created_at)
SELECT asp.id, sp.id, pp.is_primary, COALESCE(pp.created_at, NOW())
FROM player_positions pp
JOIN athlete_sport_profiles asp ON asp.athlete_user_id = pp.player_id
JOIN sports s ON s.id = asp.sport_id AND s.code = 'BASKETBALL'
JOIN player_position_metadata legacy_position ON legacy_position.id = pp.position_id
JOIN sport_positions sp ON sp.sport_id = s.id AND sp.code = legacy_position.code
ON CONFLICT (athlete_sport_profile_id, sport_position_id) DO NOTHING;

-- Compatibilità per eventuali preferred_position_id non ancora presenti in player_positions.
INSERT INTO athlete_sport_positions
  (athlete_sport_profile_id, sport_position_id, is_primary, created_at)
SELECT asp.id, sp.id, TRUE, NOW()
FROM players p
JOIN athlete_sport_profiles asp ON asp.athlete_user_id = p.id
JOIN sport_positions sp ON sp.sport_id = asp.sport_id
JOIN player_position_metadata legacy_position
  ON legacy_position.id = p.preferred_position_id
 AND legacy_position.code = sp.code
WHERE NOT EXISTS (
  SELECT 1 FROM athlete_sport_positions existing
  WHERE existing.athlete_sport_profile_id = asp.id AND existing.is_primary = TRUE
)
ON CONFLICT (athlete_sport_profile_id, sport_position_id) DO NOTHING;

COMMIT;
