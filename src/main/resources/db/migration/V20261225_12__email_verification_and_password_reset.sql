-- One-time email verification and password reset codes.
-- Apply only to Neon Validation after backup and explicit review.
BEGIN;
CREATE TABLE IF NOT EXISTS email_action_tokens (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    purpose VARCHAR(32) NOT NULL CHECK (purpose IN ('EMAIL_VERIFICATION', 'PASSWORD_RESET')),
    token_hash VARCHAR(64) NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL,
    consumed_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX IF NOT EXISTS idx_email_action_tokens_user_purpose
    ON email_action_tokens(user_id, purpose, token_hash, expires_at)
    WHERE consumed_at IS NULL;
COMMIT;
