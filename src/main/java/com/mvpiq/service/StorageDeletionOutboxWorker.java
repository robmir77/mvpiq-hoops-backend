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
                outbox.markFailed(task.id(), task.attemptCount(), task.maxAttempts(),
                        failure.getClass().getSimpleName());
                LOG.warnf("Storage deletion task %s failed; retry scheduled or dead-lettered", task.id());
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
}
