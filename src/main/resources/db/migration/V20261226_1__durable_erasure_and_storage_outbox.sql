-- DATA-019: durable, retryable erasure workflow.
-- Additive only. This migration deliberately does not delete or rewrite user data.
CREATE TABLE IF NOT EXISTS data_erasure_requests (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id UUID NOT NULL REFERENCES users(id) ON DELETE RESTRICT,
    request_type VARCHAR(24) NOT NULL DEFAULT 'ACCOUNT',
    status VARCHAR(24) NOT NULL DEFAULT 'PENDING',
    requested_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    started_at TIMESTAMPTZ,
    completed_at TIMESTAMPTZ,
    attempt_count INTEGER NOT NULL DEFAULT 0,
    next_attempt_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    last_error_code VARCHAR(80),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT ck_data_erasure_request_type CHECK (request_type IN ('ACCOUNT','MEDIA')),
    CONSTRAINT ck_data_erasure_request_status CHECK (status IN ('PENDING','PROCESSING','RETRY','COMPLETED','DEAD_LETTER','CANCELLED')),
    CONSTRAINT ck_data_erasure_attempt_count CHECK (attempt_count >= 0)
);

CREATE INDEX IF NOT EXISTS idx_data_erasure_requests_due
    ON data_erasure_requests (next_attempt_at, requested_at)
    WHERE status IN ('PENDING','RETRY');

CREATE INDEX IF NOT EXISTS idx_data_erasure_requests_user
    ON data_erasure_requests (user_id, requested_at DESC);

CREATE UNIQUE INDEX IF NOT EXISTS uq_data_erasure_active_account_request
    ON data_erasure_requests (user_id)
    WHERE request_type = 'ACCOUNT' AND status IN ('PENDING','PROCESSING','RETRY');

CREATE TABLE IF NOT EXISTS storage_deletion_outbox (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    idempotency_key VARCHAR(200) NOT NULL UNIQUE,
    erasure_request_id UUID REFERENCES data_erasure_requests(id) ON DELETE RESTRICT,
    owner_user_id UUID,
    source_type VARCHAR(40) NOT NULL,
    source_id UUID,
    provider VARCHAR(30) NOT NULL,
    bucket VARCHAR(100) NOT NULL,
    object_path TEXT NOT NULL,
    status VARCHAR(24) NOT NULL DEFAULT 'PENDING',
    attempt_count INTEGER NOT NULL DEFAULT 0,
    max_attempts INTEGER NOT NULL DEFAULT 12,
    next_attempt_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    locked_at TIMESTAMPTZ,
    last_error_code VARCHAR(80),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    completed_at TIMESTAMPTZ,
    CONSTRAINT ck_storage_deletion_status CHECK (status IN ('PENDING','PROCESSING','RETRY','COMPLETED','DEAD_LETTER','CANCELLED')),
    CONSTRAINT ck_storage_deletion_attempts CHECK (attempt_count >= 0 AND max_attempts > 0),
    CONSTRAINT ck_storage_deletion_provider CHECK (provider IN ('SUPABASE')),
    CONSTRAINT ck_storage_deletion_object_path CHECK (
        length(trim(object_path)) > 0
        AND object_path !~* '^https?://'
        AND object_path !~ '(^/|//|(^|/)\.\.?(/|$)|/$)'
        AND bucket ~ '^[A-Za-z0-9._-]{1,100}$'
    )
);

CREATE INDEX IF NOT EXISTS idx_storage_deletion_outbox_due
    ON storage_deletion_outbox (next_attempt_at, created_at)
    WHERE status IN ('PENDING','RETRY');

CREATE INDEX IF NOT EXISTS idx_storage_deletion_outbox_owner
    ON storage_deletion_outbox (owner_user_id, created_at)
    WHERE owner_user_id IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_storage_deletion_outbox_request
    ON storage_deletion_outbox (erasure_request_id)
    WHERE erasure_request_id IS NOT NULL;

COMMENT ON TABLE data_erasure_requests IS
    'Durable account/media erasure workflow. User rows are retained until all restrictive references are reconciled.';
COMMENT ON TABLE storage_deletion_outbox IS
    'Transactional intent to delete a private Storage object. Contains object coordinates only, never signed URLs or credentials.';
