-- Public team discovery is opt-in. Existing teams remain private by default.
ALTER TABLE teams
    ADD COLUMN IF NOT EXISTS publicly_discoverable BOOLEAN NOT NULL DEFAULT FALSE;

CREATE INDEX IF NOT EXISTS idx_teams_public_discovery
    ON teams (status, publicly_discoverable, name)
    WHERE status = 'ACTIVE' AND publicly_discoverable = TRUE;
