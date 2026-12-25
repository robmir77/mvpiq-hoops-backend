ALTER TABLE guardian_relationships
    ADD COLUMN rejected_by UUID REFERENCES users(id),
    ADD COLUMN rejected_at TIMESTAMPTZ,
    ADD COLUMN rejection_reason VARCHAR(500);

COMMENT ON COLUMN guardian_relationships.rejection_reason IS
    'Administrative reason communicated to both parties when a mutually accepted guardian relationship request is rejected.';
