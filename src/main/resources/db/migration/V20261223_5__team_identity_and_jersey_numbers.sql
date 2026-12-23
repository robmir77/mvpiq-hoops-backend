-- MVPiQ Hoops — team visual identity and per-team athlete jersey numbers.
-- Additive schema change; apply only to Neon Validation.
BEGIN;
ALTER TABLE teams
    ADD COLUMN primary_color VARCHAR(7) NOT NULL DEFAULT '#FF8C00',
    ADD COLUMN secondary_color VARCHAR(7) NOT NULL DEFAULT '#0B0F1A',
    ADD COLUMN logo_url VARCHAR(2048);
ALTER TABLE teams
    ADD CONSTRAINT teams_primary_color_hex_ck CHECK (primary_color ~ '^#[0-9A-F]{6}$'),
    ADD CONSTRAINT teams_secondary_color_hex_ck CHECK (secondary_color ~ '^#[0-9A-F]{6}$');
ALTER TABLE team_memberships
    ADD COLUMN jersey_number INTEGER,
    ADD CONSTRAINT team_memberships_jersey_number_ck
        CHECK (jersey_number IS NULL OR jersey_number BETWEEN 0 AND 99);
COMMIT;
