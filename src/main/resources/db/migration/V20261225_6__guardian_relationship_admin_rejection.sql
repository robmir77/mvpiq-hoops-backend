ALTER TABLE guardian_relationships
    ADD COLUMN rejected_by UUID REFERENCES users(id),
    ADD COLUMN rejected_at TIMESTAMPTZ,
    ADD COLUMN rejection_reason VARCHAR(500);

-- REJECTED is a terminal administrative decision state used by GuardianConsentService.
-- The initial table CHECK constraint allowed only PENDING, VERIFIED and REVOKED.
ALTER TABLE guardian_relationships
    DROP CONSTRAINT IF EXISTS guardian_relationships_status_check;

ALTER TABLE guardian_relationships
    ADD CONSTRAINT guardian_relationships_status_ck
    CHECK (status IN ('PENDING', 'VERIFIED', 'REVOKED', 'REJECTED'));

COMMENT ON COLUMN guardian_relationships.rejection_reason IS
    'Administrative reason communicated to both parties when a mutually accepted guardian relationship request is rejected.';
