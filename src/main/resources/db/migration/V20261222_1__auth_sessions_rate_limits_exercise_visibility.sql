-- Apply only after backup and review on the intended database environment.
CREATE TABLE IF NOT EXISTS auth_revoked_tokens (
    jti VARCHAR(64) PRIMARY KEY,
    user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    expires_at TIMESTAMPTZ NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX IF NOT EXISTS idx_auth_revoked_tokens_expires_at ON auth_revoked_tokens (expires_at);

CREATE TABLE IF NOT EXISTS auth_rate_limits (
    bucket_key VARCHAR(128) PRIMARY KEY,
    window_started_at TIMESTAMPTZ NOT NULL,
    attempts INTEGER NOT NULL CHECK (attempts >= 0),
    blocked_until TIMESTAMPTZ
);
CREATE INDEX IF NOT EXISTS idx_auth_rate_limits_blocked_until ON auth_rate_limits (blocked_until);

ALTER TABLE exercises ADD COLUMN IF NOT EXISTS visibility VARCHAR(16) NOT NULL DEFAULT 'PRIVATE';
-- Preserve the existing public catalog as closely as possible.
UPDATE exercises e
SET visibility = CASE
    WHEN u.public_profile = TRUE AND u.deleted_at IS NULL AND COALESCE(u.status, 'ACTIVE') = 'ACTIVE'
    THEN 'PUBLIC' ELSE 'PRIVATE' END
FROM users u
WHERE e.owner_id = u.id;
