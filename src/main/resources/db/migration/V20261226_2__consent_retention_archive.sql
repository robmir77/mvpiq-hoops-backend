-- DATA-019: archive minimal consent evidence after the approved 24-month post-revocation period.
-- Additive and fail-closed: no rows are removed until the scheduled retention worker is explicitly enabled.
ALTER TABLE data_erasure_requests
    ADD COLUMN IF NOT EXISTS legal_hold BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN IF NOT EXISTS manual_review_required BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN IF NOT EXISTS review_reason_code VARCHAR(80),
    ADD COLUMN IF NOT EXISTS pseudonym_id UUID,
    ADD COLUMN IF NOT EXISTS tombstoned_at TIMESTAMPTZ,
    ADD COLUMN IF NOT EXISTS inventory_completed_at TIMESTAMPTZ,
    ADD COLUMN IF NOT EXISTS reviewed_by_user_id UUID REFERENCES users(id) ON DELETE RESTRICT,
    ADD COLUMN IF NOT EXISTS reviewed_at TIMESTAMPTZ,
    ADD COLUMN IF NOT EXISTS review_notes VARCHAR(500);

ALTER TABLE team_matches
    ADD COLUMN IF NOT EXISTS season_end_at TIMESTAMPTZ,
    ADD COLUMN IF NOT EXISTS season_end_set_by UUID REFERENCES users(id) ON DELETE SET NULL,
    ADD COLUMN IF NOT EXISTS season_end_set_at TIMESTAMPTZ;
CREATE INDEX IF NOT EXISTS idx_team_matches_season_end
    ON team_matches (season_end_at)
    WHERE season_end_at IS NOT NULL;

ALTER TABLE data_erasure_requests
    DROP CONSTRAINT IF EXISTS ck_data_erasure_request_status;
ALTER TABLE data_erasure_requests
    ADD CONSTRAINT ck_data_erasure_request_status
    CHECK (status IN ('PENDING','PROCESSING','RETRY','COMPLETED','DEAD_LETTER','CANCELLED','REVIEW_REQUIRED'));

CREATE TABLE IF NOT EXISTS data_retention_holds (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id UUID NOT NULL REFERENCES users(id) ON DELETE RESTRICT,
    hold_code VARCHAR(80) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    expires_at TIMESTAMPTZ,
    CONSTRAINT ck_data_retention_hold_code CHECK (length(trim(hold_code)) > 0)
);
CREATE INDEX IF NOT EXISTS idx_data_retention_holds_user
    ON data_retention_holds (user_id, expires_at);

CREATE TABLE IF NOT EXISTS consent_evidence_archive (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    pseudonym_id UUID NOT NULL,
    consent_type VARCHAR(80) NOT NULL,
    policy_version VARCHAR(80) NOT NULL,
    final_status VARCHAR(20) NOT NULL,
    source VARCHAR(40) NOT NULL,
    revoked_at TIMESTAMPTZ NOT NULL,
    event_count INTEGER NOT NULL,
    archived_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT ck_consent_archive_status CHECK (final_status = 'REVOKED'),
    CONSTRAINT ck_consent_archive_event_count CHECK (event_count > 0)
);
CREATE INDEX IF NOT EXISTS idx_consent_evidence_archive_pseudonym
    ON consent_evidence_archive (pseudonym_id, archived_at);

-- Keep the consent ledger append-only for application writes. A narrowly scoped,
-- SECURITY DEFINER retention function may delete only after archiving a revoked series.
CREATE OR REPLACE FUNCTION public.prevent_consent_record_mutation()
RETURNS trigger
LANGUAGE plpgsql
AS $function$
BEGIN
    IF TG_OP = 'DELETE'
       AND current_setting('app.consent_retention_job', true) = 'on'
       AND current_user <> session_user THEN
        RETURN OLD;
    END IF;
    RAISE EXCEPTION 'consent_records is append-only; insert a new event instead';
END;
$function$;

CREATE OR REPLACE FUNCTION public.archive_expired_consent_records(
    p_as_of TIMESTAMPTZ,
    p_limit INTEGER
)
RETURNS INTEGER
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, pg_temp
AS $function$
DECLARE
    candidate RECORD;
    archived_groups INTEGER := 0;
BEGIN
    IF p_as_of IS NULL OR p_as_of > now() THEN
        RAISE EXCEPTION 'p_as_of must be non-null and cannot be in the future';
    END IF;

    PERFORM set_config('app.consent_retention_job', 'on', true);

    FOR candidate IN
        WITH latest AS (
            SELECT DISTINCT ON (subject_user_id, consent_type, evidence_reference, trainer_user_id, guardian_relationship_id)
                subject_user_id,
                consent_type,
                evidence_reference,
                trainer_user_id,
                guardian_relationship_id,
                status,
                policy_version,
                source,
                occurred_at
            FROM consent_records
            ORDER BY subject_user_id, consent_type, evidence_reference, trainer_user_id, guardian_relationship_id,
                     occurred_at DESC, created_at DESC, id DESC
        )
        SELECT l.subject_user_id, l.consent_type, l.evidence_reference,
               l.trainer_user_id, l.guardian_relationship_id,
               l.policy_version, l.source, l.occurred_at AS revoked_at,
               COUNT(c.id)::INTEGER AS event_count
        FROM latest l
        JOIN consent_records c
          ON c.subject_user_id = l.subject_user_id
         AND c.consent_type = l.consent_type
         AND c.evidence_reference IS NOT DISTINCT FROM l.evidence_reference
         AND c.trainer_user_id IS NOT DISTINCT FROM l.trainer_user_id
         AND c.guardian_relationship_id IS NOT DISTINCT FROM l.guardian_relationship_id
        WHERE l.status = 'REVOKED'
          AND l.occurred_at <= p_as_of - INTERVAL '24 months'
          AND NOT EXISTS (
              SELECT 1
              FROM data_retention_holds h
              WHERE h.user_id IN (l.subject_user_id, l.trainer_user_id)
                AND (h.expires_at IS NULL OR h.expires_at > p_as_of)
          )
          AND NOT EXISTS (
              SELECT 1
              FROM data_erasure_requests er
              WHERE er.user_id IN (l.subject_user_id, l.trainer_user_id)
                AND er.legal_hold = TRUE
          )
          AND NOT EXISTS (
              SELECT 1
              FROM guardian_relationships gr
              JOIN data_retention_holds h ON h.user_id IN (gr.athlete_user_id, gr.guardian_user_id)
              WHERE gr.id = l.guardian_relationship_id
                AND (h.expires_at IS NULL OR h.expires_at > p_as_of)
          )
          AND NOT EXISTS (
              SELECT 1
              FROM guardian_relationships gr
              JOIN data_erasure_requests er ON er.user_id IN (gr.athlete_user_id, gr.guardian_user_id)
              WHERE gr.id = l.guardian_relationship_id AND er.legal_hold = TRUE
          )
        GROUP BY l.subject_user_id, l.consent_type, l.evidence_reference,
                 l.trainer_user_id, l.guardian_relationship_id,
                 l.policy_version, l.source, l.occurred_at
        ORDER BY l.occurred_at
        LIMIT LEAST(GREATEST(COALESCE(p_limit, 1), 1), 1000)
    LOOP
        INSERT INTO consent_evidence_archive (
            pseudonym_id, consent_type, policy_version, final_status,
            source, revoked_at, event_count, archived_at
        ) VALUES (
            gen_random_uuid(), candidate.consent_type, candidate.policy_version,
            'REVOKED', candidate.source, candidate.revoked_at,
            candidate.event_count, p_as_of
        );

        DELETE FROM consent_records
         WHERE subject_user_id = candidate.subject_user_id
           AND consent_type = candidate.consent_type
           AND evidence_reference IS NOT DISTINCT FROM candidate.evidence_reference
           AND trainer_user_id IS NOT DISTINCT FROM candidate.trainer_user_id
           AND guardian_relationship_id IS NOT DISTINCT FROM candidate.guardian_relationship_id;

        archived_groups := archived_groups + 1;
    END LOOP;

    RETURN archived_groups;
END;
$function$;

REVOKE ALL ON FUNCTION public.archive_expired_consent_records(TIMESTAMPTZ, INTEGER) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION public.archive_expired_consent_records(TIMESTAMPTZ, INTEGER) TO mvpiq_backend_app;

COMMENT ON TABLE consent_evidence_archive IS
    'Minimized, non-linkable evidence retained after the 24-month post-revocation period; excludes user IDs, guardian IDs and evidence references.';
COMMENT ON TABLE data_retention_holds IS
    'Explicit legal/statutory retention holds; active holds prevent consent evidence archival and erasure completion.';
