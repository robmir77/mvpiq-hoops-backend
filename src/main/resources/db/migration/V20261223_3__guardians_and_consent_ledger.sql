-- MVPiQ Hoops — Fase 1: relazioni tutore-atleta e registro append-only dei consensi.
-- Migration additiva. Applicare esclusivamente su Neon Validation.
-- Non attribuisce automaticamente poteri di accesso a trainer o membri di organizzazioni.
BEGIN;

CREATE TABLE IF NOT EXISTS guardian_relationships (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  athlete_user_id UUID NOT NULL REFERENCES athlete_profiles(user_id) ON DELETE RESTRICT,
  guardian_user_id UUID NOT NULL REFERENCES users(id) ON DELETE RESTRICT,
  relationship_type VARCHAR(40) NOT NULL,
  status VARCHAR(20) NOT NULL DEFAULT 'PENDING'
    CHECK (status IN ('PENDING','VERIFIED','REVOKED')),
  requested_by UUID NOT NULL REFERENCES users(id) ON DELETE RESTRICT,
  verified_by UUID REFERENCES users(id) ON DELETE RESTRICT,
  verified_at TIMESTAMPTZ,
  created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
  CONSTRAINT guardian_relationship_not_self_ck CHECK (athlete_user_id <> guardian_user_id),
  CONSTRAINT guardian_relationship_verification_ck
    CHECK ((status <> 'VERIFIED') OR (verified_at IS NOT NULL AND verified_by IS NOT NULL))
);
CREATE UNIQUE INDEX IF NOT EXISTS ux_guardian_relationship_pending_or_verified
  ON guardian_relationships(athlete_user_id, guardian_user_id)
  WHERE status IN ('PENDING','VERIFIED');
CREATE INDEX IF NOT EXISTS idx_guardian_relationship_guardian_status
  ON guardian_relationships(guardian_user_id, status);
CREATE INDEX IF NOT EXISTS idx_guardian_relationship_athlete_status
  ON guardian_relationships(athlete_user_id, status);

-- Ogni riga è un evento di consenso, non uno stato sovrascrivibile.
-- Lo stato corrente si ricava dall'evento più recente per subject + consent_type.
CREATE TABLE IF NOT EXISTS consent_records (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  subject_user_id UUID NOT NULL REFERENCES users(id) ON DELETE RESTRICT,
  consent_type VARCHAR(80) NOT NULL,
  policy_version VARCHAR(80) NOT NULL,
  status VARCHAR(20) NOT NULL
    CHECK (status IN ('GRANTED','REVOKED','DENIED')),
  event_by UUID NOT NULL REFERENCES users(id) ON DELETE RESTRICT,
  guardian_relationship_id UUID REFERENCES guardian_relationships(id) ON DELETE RESTRICT,
  source VARCHAR(40) NOT NULL,
  evidence_reference TEXT,
  occurred_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
  created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX IF NOT EXISTS idx_consent_subject_type_time
  ON consent_records(subject_user_id, consent_type, occurred_at DESC, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_consent_guardian_relationship
  ON consent_records(guardian_relationship_id)
  WHERE guardian_relationship_id IS NOT NULL;

-- Registro probatorio append-only: correzioni e revoche sono nuovi eventi.
CREATE OR REPLACE FUNCTION prevent_consent_record_mutation()
RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
  RAISE EXCEPTION 'consent_records is append-only; insert a new event instead';
END;
$$;
DROP TRIGGER IF EXISTS trg_consent_records_no_update ON consent_records;
CREATE TRIGGER trg_consent_records_no_update
  BEFORE UPDATE OR DELETE ON consent_records
  FOR EACH ROW EXECUTE FUNCTION prevent_consent_record_mutation();

COMMIT;
