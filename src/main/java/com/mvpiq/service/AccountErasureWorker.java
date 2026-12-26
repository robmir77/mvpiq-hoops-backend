package com.mvpiq.service;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import jakarta.transaction.Transactional;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import io.quarkus.scheduler.Scheduled;
import org.jboss.logging.Logger;
import java.util.List;
import java.util.UUID;

@ApplicationScoped
public class AccountErasureWorker {
    private static final Logger LOG = Logger.getLogger(AccountErasureWorker.class);
    @Inject EntityManager entityManager;
    @Inject AccountErasureProcessor processor;

    @ConfigProperty(name = "data.erasure.worker.enabled", defaultValue = "false")
    boolean enabled;

    @Scheduled(every = "60s", concurrentExecution = Scheduled.ConcurrentExecution.SKIP)
    void processAccountErasureRequests() {
        if (!enabled) return;
        for (UUID requestId : claimDueRequests(5)) {
            try {
                processor.process(requestId);
            } catch (RuntimeException failure) {
                String errorCode = safeErrorCode(failure);
                markRetryOrReview(requestId, errorCode);
                LOG.errorf("Account erasure request %s failed (%s); retry or review state recorded",
                        requestId, errorCode);
            }
        }
        processor.reconcile();
    }

    @Transactional
    List<UUID> claimDueRequests(int limit) {
        entityManager.createNativeQuery(
                "UPDATE data_erasure_requests SET status = CASE WHEN attempt_count >= 12 " +
                "THEN 'REVIEW_REQUIRED' ELSE 'RETRY' END, " +
                "review_reason_code = CASE WHEN attempt_count >= 12 THEN 'ERASURE_WORKER_MAX_ATTEMPTS' ELSE NULL END, " +
                "started_at = NULL, next_attempt_at = now() + make_interval(secs => LEAST(21600, CAST(30 * power(2, LEAST(attempt_count, 10)) AS integer))), updated_at = now() " +
                "WHERE status = 'PROCESSING' AND inventory_completed_at IS NULL " +
                "AND started_at < now() - interval '10 minutes'")
                .executeUpdate();

        List<?> ids = entityManager.createNativeQuery(
                "WITH due AS (SELECT id FROM data_erasure_requests " +
                "WHERE status IN ('PENDING','RETRY') AND next_attempt_at <= now() " +
                "ORDER BY next_attempt_at, requested_at LIMIT :batch FOR UPDATE SKIP LOCKED) " +
                "UPDATE data_erasure_requests r SET status = 'PROCESSING', attempt_count = attempt_count + 1, " +
                "started_at = now(), updated_at = now() FROM due WHERE r.id = due.id " +
                "RETURNING r.id")
                .setParameter("batch", Math.max(1, Math.min(limit, 20))).getResultList();
        return ids.stream().map(id -> (UUID) id).toList();
    }

    private String safeErrorCode(RuntimeException failure) {
        Throwable current = failure;
        while (current != null) {
            if ("QueryParameterException".equals(current.getClass().getSimpleName())) {
                String message = current.getMessage();
                if (message != null) {
                    java.util.regex.Matcher matcher = java.util.regex.Pattern.compile(
                            "(?i)(?:named parameter|parameter)\\s*[\\[\\]:'\\\"]*([A-Za-z][A-Za-z0-9_]*)")
                            .matcher(message);
                    if (matcher.find()) {
                        return "QUERY_PARAMETER_" + matcher.group(1).toUpperCase(java.util.Locale.ROOT);
                    }
                }
                return "QUERY_PARAMETER_ERROR";
            }
            current = current.getCause();
        }
        return failure.getClass().getSimpleName();
    }

    @Transactional
    void markRetryOrReview(UUID requestId, String errorCode) {
        entityManager.createNativeQuery(
                "UPDATE data_erasure_requests SET status = CASE WHEN attempt_count >= 12 " +
                "THEN 'REVIEW_REQUIRED' ELSE 'RETRY' END, " +
                "review_reason_code = CASE WHEN attempt_count >= 12 THEN 'ERASURE_WORKER_MAX_ATTEMPTS' ELSE NULL END, " +
                "last_error_code = :error, started_at = NULL, next_attempt_at = now() + make_interval(secs => LEAST(21600, CAST(30 * power(2, LEAST(attempt_count, 10)) AS integer))), updated_at = now() " +
                "WHERE id = :id AND status = 'PROCESSING'")
                .setParameter("error", errorCode == null ? "ERASURE_WORKER_FAILED" : errorCode.substring(0, Math.min(80, errorCode.length())))
                .setParameter("id", requestId).executeUpdate();
    }
}
