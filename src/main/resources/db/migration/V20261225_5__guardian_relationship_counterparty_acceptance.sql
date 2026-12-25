ALTER TABLE guardian_relationships
    ADD COLUMN accepted_by UUID REFERENCES users(id),
    ADD COLUMN accepted_at TIMESTAMPTZ;

CREATE INDEX idx_guardian_relationships_pending_acceptance
    ON guardian_relationships (status, accepted_at, created_at);
