package com.mvpiq.service;

import io.quarkus.scheduler.Scheduled;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import jakarta.transaction.Transactional;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jboss.logging.Logger;
import org.eclipse.microprofile.config.inject.ConfigProperty;

/**
 * Removes only report attachments whose explicit retention_until was set to
 * the season-end + 24-month deadline. A null deadline is deliberately retained.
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
            int queued = entityManager.createNativeQuery(
                    "WITH due AS (" +
                    " SELECT id, official_report_path FROM team_match_reports " +
                    " WHERE retention_until IS NOT NULL AND retention_until <= now() " +
                    " AND official_report_path IS NOT NULL AND length(trim(official_report_path)) > 0 " +
                    " AND official_report_path !~* '^https?://' " +
                    " ORDER BY retention_until FOR UPDATE SKIP LOCKED LIMIT 50" +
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
