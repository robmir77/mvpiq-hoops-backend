package com.mvpiq.service;

import io.quarkus.scheduler.Scheduled;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jboss.logging.Logger;

@ApplicationScoped
public class StorageDeletionOutboxWorker {
    private static final Logger LOG = Logger.getLogger(StorageDeletionOutboxWorker.class);
    @Inject StorageDeletionOutboxService outbox;
    @Inject SupabaseStorageService storage;

    @ConfigProperty(name = "data.storage-deletion.worker.enabled", defaultValue = "false")
    boolean enabled;

    private volatile long lastReportedDeadLetterCount = -1;

    @Scheduled(every = "30s", concurrentExecution = Scheduled.ConcurrentExecution.SKIP)
    void processDueDeletions() {
        if (!enabled) return;
        for (StorageDeletionOutboxService.Task task : outbox.claimDue(20)) {
            try {
                if (outbox.isErasureOnHold(task.erasureRequestId())) {
                    outbox.pauseForLegalHold(task.id());
                    continue;
                }
                storage.deleteVideo(task.objectPath(), task.bucket());
                outbox.markCompleted(task.id());
            } catch (RuntimeException failure) {
                String errorCode = safeErrorCode(failure);
                outbox.markFailed(task.id(), task.attemptCount(), task.maxAttempts(), errorCode);
                LOG.warnf("Storage deletion task %s failed (%s); retry scheduled or dead-lettered",
                        task.id(), errorCode);
            }
        }

        // Dead letters remain durable and visible; emit an operational alert without
        // logging object paths, owner IDs, signed URLs or provider response bodies.
        long deadLetters = outbox.countDeadLetters();
        if (deadLetters > 0 && deadLetters != lastReportedDeadLetterCount) {
            LOG.errorf("Storage deletion outbox has %d dead-letter task(s); operator reconciliation is required", deadLetters);
        }
        lastReportedDeadLetterCount = deadLetters;
    }

    private String safeErrorCode(RuntimeException failure) {
        Throwable current = failure;
        while (current != null) {
            String message = current.getMessage();
            if (message != null) {
                java.util.regex.Matcher matcher = java.util.regex.Pattern.compile(
                        "Storage delete failed: HTTP ([0-9]{3})(?: ([A-Z_]+))?").matcher(message);
                if (matcher.matches()) {
                    return "HTTP_" + matcher.group(1)
                            + (matcher.group(2) == null ? "" : "_" + matcher.group(2));
                }
            }
            if (message != null && message.matches("Storage object cleanup was not confirmed: HTTP [0-9]{3}")) {
                return "OBJECT_STILL_PRESENT";
            }
            if (message != null && message.matches("Storage bucket existence could not be confirmed: HTTP [0-9]{3}")) {
                return "BUCKET_VERIFY_FAILED";
            }
            String type = current.getClass().getSimpleName();
            if ("HttpTimeoutException".equals(type)) return "HTTP_TIMEOUT";
            if ("ConnectException".equals(type)) return "CONNECT_ERROR";
            if ("IllegalStateException".equals(type)
                    && message != null && message.startsWith("Supabase Storage is not configured")) {
                return "STORAGE_NOT_CONFIGURED";
            }
            current = current.getCause();
        }
        return failure.getClass().getSimpleName();
    }
}
