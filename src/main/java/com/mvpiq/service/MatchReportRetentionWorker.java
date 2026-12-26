package com.mvpiq.service;

import io.quarkus.scheduler.Scheduled;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import jakarta.transaction.Transactional;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jboss.logging.Logger;

/**
 * Removes report attachments only after an administrator records the actual
 * season end; the retention deadline is season_end_at + 24 months. A null
 * season end is deliberately retained.
 */
@ApplicationScoped
public class MatchReportRetentionWorker {
    private static final Logger LOG = Logger.getLogger(MatchReportRetentionWorker.class);

    @Inject EntityManager entityManager;

    @ConfigProperty(name = "supabase.bucket.match-reports", defaultValue = "match-reports")
    String matchReportsBucket;

    @ConfigProperty(name = "data.retention.match-reports.enabled", defaultValue = "false")
    boolean enabled;

    @Scheduled(cron = "0 45 3 * * ?", concurrentExecution = Scheduled.ConcurrentExecution.SKIP)
    @Transactional
    void deleteExpiredReportAttachments() {
        if (!enabled) return;
        try {
            // Match the account-erasure/legal-hold lock order: lock all report
            // actors' user rows in stable UUID order before locking report rows.
            // Hold creation takes the same user-row lock, so the retention
            // decision cannot race a newly-created legal hold.
            entityManager.createNativeQuery(
                    "SELECT id FROM users WHERE id IN (" +
                    " SELECT created_by FROM team_match_reports WHERE created_by IS NOT NULL " +
                    " AND team_match_id IN (SELECT id FROM team_matches WHERE season_end_at IS NOT NULL " +
                    " AND season_end_at + interval '24 months' <= now()) " +
                    " UNION SELECT submitted_by FROM team_match_reports WHERE submitted_by IS NOT NULL " +
                    " AND team_match_id IN (SELECT id FROM team_matches WHERE season_end_at IS NOT NULL " +
                    " AND season_end_at + interval '24 months' <= now()) " +
                    " UNION SELECT confirmed_by FROM team_match_reports WHERE confirmed_by IS NOT NULL " +
                    " AND team_match_id IN (SELECT id FROM team_matches WHERE season_end_at IS NOT NULL " +
                    " AND season_end_at + interval '24 months' <= now()) " +
                    ") ORDER BY id FOR UPDATE")
                    .getResultList();

            int queued = entityManager.createNativeQuery(
                    "WITH due AS (" +
                    " SELECT r.id, r.official_report_path FROM team_match_reports r " +
                    " JOIN team_matches m ON m.id = r.team_match_id " +
                    " WHERE m.season_end_at IS NOT NULL AND m.season_end_at + interval '24 months' <= now() " +
                    " AND r.official_report_path IS NOT NULL AND length(trim(r.official_report_path)) > 0 " +
                    " AND r.official_report_path !~* '^https?://' " +
                    " AND r.official_report_path !~ '(^/|//|(^|/)\\.\\.?(/|$)|/$)' " +
                    " AND NOT EXISTS (SELECT 1 FROM data_retention_holds h " +
                    " WHERE h.user_id IN (r.created_by, r.submitted_by, r.confirmed_by) " +
                    " AND (h.expires_at IS NULL OR h.expires_at > now())) " +
                    " AND NOT EXISTS (SELECT 1 FROM data_erasure_requests er " +
                    " WHERE er.user_id IN (r.created_by, r.submitted_by, r.confirmed_by) AND er.legal_hold = TRUE) " +
                    " ORDER BY m.season_end_at LIMIT 50 FOR UPDATE OF r SKIP LOCKED" +
                    "), queued AS (" +
                    " INSERT INTO storage_deletion_outbox " +
                    " (id, idempotency_key, source_type, source_id, provider, bucket, object_path, status, " +
                    " attempt_count, max_attempts, next_attempt_at, created_at, updated_at) " +
                    " SELECT gen_random_uuid(), 'MATCH_REPORT:' || d.id::text, 'MATCH_REPORT', d.id, " +
                    " 'SUPABASE', :bucket, d.official_report_path, 'PENDING', 0, 12, now(), now(), now() " +
                    " FROM due d ON CONFLICT (idempotency_key) DO NOTHING RETURNING source_id" +
                    ") " +
                    "UPDATE team_match_reports r SET official_report_path = NULL, official_report_url = NULL, " +
                    "official_report_file_name = NULL, official_report_mime_type = NULL, " +
                    "official_report_size_bytes = NULL, updated_at = now() " +
                    "FROM due d WHERE r.id = d.id AND (" +
                    "EXISTS (SELECT 1 FROM queued q WHERE q.source_id = d.id) OR " +
                    "EXISTS (SELECT 1 FROM storage_deletion_outbox o WHERE o.idempotency_key = 'MATCH_REPORT:' || d.id::text))")
                    .setParameter("bucket", matchReportsBucket)
                    .executeUpdate();
            if (queued > 0) LOG.infof("Queued %d expired match-report attachment(s) for durable Storage deletion", queued);
        } catch (RuntimeException failure) {
            LOG.error("Match-report retention job failed; report metadata was not intentionally cleared", failure);
        }
    }
}
