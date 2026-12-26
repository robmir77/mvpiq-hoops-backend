-- DATA-019: record Storage/database reconciliation findings without deleting anything automatically.
CREATE TABLE IF NOT EXISTS storage_reconciliation_findings (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    bucket VARCHAR(100) NOT NULL,
    object_path TEXT NOT NULL,
    finding_type VARCHAR(32) NOT NULL,
    status VARCHAR(24) NOT NULL DEFAULT 'REVIEW_REQUIRED',
    first_seen_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    last_seen_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    resolved_at TIMESTAMPTZ,
    occurrences INTEGER NOT NULL DEFAULT 1,
    CONSTRAINT ck_storage_reconciliation_finding_type
        CHECK (finding_type IN ('UNREFERENCED_OBJECT','MISSING_OBJECT')),
    CONSTRAINT ck_storage_reconciliation_status
        CHECK (status IN ('REVIEW_REQUIRED','RESOLVED')),
    CONSTRAINT ck_storage_reconciliation_path
        CHECK (length(trim(object_path)) > 0
               AND object_path !~* '^https?://'
               AND object_path !~ '(^/|//|(^|/)\.\.?(/|$)|/$)'
               AND bucket ~ '^[A-Za-z0-9._-]{1,100}$')
);
CREATE UNIQUE INDEX IF NOT EXISTS uq_storage_reconciliation_finding
    ON storage_reconciliation_findings (bucket, object_path, finding_type);
CREATE INDEX IF NOT EXISTS idx_storage_reconciliation_open
    ON storage_reconciliation_findings (status, last_seen_at)
    WHERE status = 'REVIEW_REQUIRED';

COMMENT ON TABLE storage_reconciliation_findings IS
    'Read-only Storage inventory discrepancies. Findings require review; reconciliation never deletes objects automatically.';
)
);
CREATE UNIQUE INDEX IF NOT EXISTS uq_storage_reconciliation_finding
    ON storage_reconciliation_findings (bucket, object_path, finding_type);
CREATE INDEX IF NOT EXISTS idx_storage_reconciliation_open
    ON storage_reconciliation_findings (status, last_seen_at)
    WHERE status = 'REVIEW_REQUIRED';

COMMENT ON TABLE storage_reconciliation_findings IS
    'Read-only Storage inventory discrepancies. Findings require review; reconciliation never deletes objects automatically.';
