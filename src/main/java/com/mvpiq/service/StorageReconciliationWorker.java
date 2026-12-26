package com.mvpiq.service;

import io.quarkus.scheduler.Scheduled;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jboss.logging.Logger;
import java.util.List;
import java.util.Set;
import java.util.LinkedHashSet;

@ApplicationScoped
public class StorageReconciliationWorker {
    private static final Logger LOG = Logger.getLogger(StorageReconciliationWorker.class);

    @Inject SupabaseStorageService storage;
    @Inject StorageReconciliationService reconciliation;

    @ConfigProperty(name = "data.retention.storage-reconciliation.enabled", defaultValue = "false")
    boolean enabled;
    @ConfigProperty(name = "supabase.bucket.videos")
    String videosBucket;
    @ConfigProperty(name = "supabase.bucket.private-videos", defaultValue = "private-videos")
    String privateVideosBucket;
    @ConfigProperty(name = "supabase.bucket.match-reports", defaultValue = "match-reports")
    String reportsBucket;
    @ConfigProperty(name = "supabase.bucket.profile-images")
    String profileImagesBucket;
    @Scheduled(cron = "0 30 4 ? * SUN", concurrentExecution = Scheduled.ConcurrentExecution.SKIP)
    void reconcileStorageAndDatabase() {
        if (!enabled) return;
        // Frames are deliberately excluded until a persisted DB reference/bucket mapping exists.
        Set<String> buckets = new LinkedHashSet<>(List.of(videosBucket, privateVideosBucket, reportsBucket, profileImagesBucket));
        for (String bucket : buckets) {
            try {
                List<String> objects = storage.listBucketObjects(bucket);
                int open = reconciliation.recordBucketInventory(
                        bucket, objects, reportsBucket, videosBucket, privateVideosBucket);
                LOG.infof("Storage reconciliation completed for bucket %s: %d object(s), %d open finding(s)",
                        bucket, objects.size(), open);
            } catch (RuntimeException failure) {
                LOG.errorf("Storage reconciliation failed for bucket %s; no objects were deleted", bucket);
            }
        }
    }
}
