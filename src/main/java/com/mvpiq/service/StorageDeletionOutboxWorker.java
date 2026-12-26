package com.mvpiq.service;

import io.quarkus.scheduler.Scheduled;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.jboss.logging.Logger;

@ApplicationScoped
public class StorageDeletionOutboxWorker {
    private static final Logger LOG = Logger.getLogger(StorageDeletionOutboxWorker.class);
    @Inject StorageDeletionOutboxService outbox;
    @Inject SupabaseStorageService storage;

    @Scheduled(every = "30s", concurrentExecution = Scheduled.ConcurrentExecution.SKIP)
    void processDueDeletions() {
        for (StorageDeletionOutboxService.Task task : outbox.claimDue(20)) {
            try {
                storage.deleteVideo(task.objectPath(), task.bucket());
                outbox.markCompleted(task.id());
            } catch (RuntimeException failure) {
                outbox.markFailed(task.id(), task.attemptCount(), task.maxAttempts(),
                        failure.getClass().getSimpleName());
                LOG.warnf("Storage deletion task %s failed; retry scheduled or dead-lettered", task.id());
            }
        }
    }
}
