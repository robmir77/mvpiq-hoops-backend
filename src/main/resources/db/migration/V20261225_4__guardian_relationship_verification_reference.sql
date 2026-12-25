ALTER TABLE guardian_relationships
    ADD COLUMN verification_reference VARCHAR(500);

COMMENT ON COLUMN guardian_relationships.verification_reference IS
    'Administrative verification reference confirming that identity and legal authority were checked outside the app.';
