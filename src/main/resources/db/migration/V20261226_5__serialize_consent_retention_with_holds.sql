-- DATA-019: serialize consent-evidence archival with legal-hold creation.
-- The worker remains disabled by default; this migration only hardens the function.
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
    active_hold BOOLEAN;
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
              SELECT 1 FROM data_retention_holds h
              WHERE h.user_id IN (l.subject_user_id, l.trainer_user_id)
                AND (h.expires_at IS NULL OR h.expires_at > p_as_of)
          )
          AND NOT EXISTS (
              SELECT 1 FROM data_erasure_requests er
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
        -- Hold creation locks the same user row. Lock all subjects in a stable
        -- order, then re-check holds using a fresh statement snapshot before
        -- archiving/deleting the immutable consent event series.
        PERFORM u.id
          FROM users u
         WHERE u.id IN (
             candidate.subject_user_id,
             candidate.trainer_user_id,
             (SELECT gr.athlete_user_id FROM guardian_relationships gr
               WHERE gr.id = candidate.guardian_relationship_id),
             (SELECT gr.guardian_user_id FROM guardian_relationships gr
               WHERE gr.id = candidate.guardian_relationship_id)
         )
         ORDER BY u.id
         FOR UPDATE;

        SELECT
            EXISTS (
                SELECT 1 FROM data_retention_holds h
                 WHERE h.user_id IN (
                     candidate.subject_user_id,
                     candidate.trainer_user_id,
                     (SELECT gr.athlete_user_id FROM guardian_relationships gr
                       WHERE gr.id = candidate.guardian_relationship_id),
                     (SELECT gr.guardian_user_id FROM guardian_relationships gr
                       WHERE gr.id = candidate.guardian_relationship_id)
                 )
                   AND (h.expires_at IS NULL OR h.expires_at > p_as_of)
            )
            OR EXISTS (
                SELECT 1 FROM data_erasure_requests er
                 WHERE er.user_id IN (
                     candidate.subject_user_id,
                     candidate.trainer_user_id,
                     (SELECT gr.athlete_user_id FROM guardian_relationships gr
                       WHERE gr.id = candidate.guardian_relationship_id),
                     (SELECT gr.guardian_user_id FROM guardian_relationships gr
                       WHERE gr.id = candidate.guardian_relationship_id)
                 )
                   AND er.legal_hold = TRUE
            )
        INTO active_hold;

        IF active_hold THEN
            CONTINUE;
        END IF;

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
