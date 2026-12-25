ALTER TABLE consent_records
    ADD COLUMN trainer_user_id UUID REFERENCES users(id);

CREATE INDEX idx_consent_records_subject_type_trainer_latest
    ON consent_records (subject_user_id, consent_type, trainer_user_id, occurred_at DESC, created_at DESC);
