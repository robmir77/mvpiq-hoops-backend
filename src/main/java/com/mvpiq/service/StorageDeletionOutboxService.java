package com.mvpiq.service;

import com.mvpiq.model.StorageDeletionOutbox;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.transaction.Transactional;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@ApplicationScoped
public class StorageDeletionOutboxService {
    @Inject EntityManager entityManager;

    public record Task(UUID id, String bucket, String objectPath, int attemptCount, int maxAttempts) {}

    @Transactional
    public void enqueueMediaDeletion(UUID ownerId, UUID mediaId, String bucket, String objectPath) {
        if (objectPath == null || objectPath.isBlank()) return;
        String idempotencyKey = "MEDIA:" + mediaId;
        Number existing = (Number) entityManager.createNativeQuery(
                "SELECT count(*) FROM storage_deletion_outbox WHERE idempotency_key = :key")
                .setParameter("key", idempotencyKey).getSingleResult();
        if (existing.longValue() > 0) return;

        StorageDeletionOutbox item = new StorageDeletionOutbox();
        item.idempotencyKey = idempotencyKey;
        item.ownerUserId = ownerId;
        item.sourceType = "MEDIA_ASSET";
        item.sourceId = mediaId;
        item.provider = "SUPABASE";
        item.bucket = bucket;
        item.objectPath = objectPath;
        item.status = "PENDING";
        item.attemptCount = 0;
        item.maxAttempts = 12;
        item.nextAttemptAt = OffsetDateTime.now();
        entityManager.persist(item);
    }

    @Transactional
    public List<Task> claimDue(int limit) {
        List<?> ids = entityManager.createNativeQuery(
                "SELECT id FROM storage_deletion_outbox " +
                "WHERE status IN ('PENDING','RETRY') AND next_attempt_at <= now() " +
                "ORDER BY next_attempt_at, created_at FOR UPDATE SKIP LOCKED")
                .setMaxResults(Math.max(1, Math.min(limit, 100))).getResultList();
        List<Task> tasks = new ArrayList<>();
        for (Object rawId : ids) {
            UUID id = (UUID) rawId;
            StorageDeletionOutbox item = entityManager.find(StorageDeletionOutbox.class, id, LockModeType.PESSIMISTIC_WRITE);
            if (item == null || !("PENDING".equals(item.status) || "RETRY".equals(item.status))) continue;
            item.status = "PROCESSING";
            item.lockedAt = OffsetDateTime.now();
            item.attemptCount++;
            tasks.add(new Task(item.id, item.bucket, item.objectPath, item.attemptCount, item.maxAttempts));
        }
        return tasks;
    }

    @Transactional
    public void markCompleted(UUID id) {
        StorageDeletionOutbox item = entityManager.find(StorageDeletionOutbox.class, id, LockModeType.PESSIMISTIC_WRITE);
        if (item == null) return;
        item.status = "COMPLETED";
        item.completedAt = OffsetDateTime.now();
        item.lockedAt = null;
        item.lastErrorCode = null;
    }

    @Transactional
    public void markFailed(UUID id, int attemptCount, int maxAttempts, String errorCode) {
        StorageDeletionOutbox item = entityManager.find(StorageDeletionOutbox.class, id, LockModeType.PESSIMISTIC_WRITE);
        if (item == null) return;
        item.lockedAt = null;
        item.lastErrorCode = errorCode == null ? "STORAGE_DELETE_FAILED" : errorCode.substring(0, Math.min(80, errorCode.length()));
        if (attemptCount >= maxAttempts) {
            item.status = "DEAD_LETTER";
        } else {
            long delaySeconds = Math.min(21600L, 30L * (1L << Math.min(10, Math.max(0, attemptCount - 1))));
            item.status = "RETRY";
            item.nextAttemptAt = OffsetDateTime.now().plusSeconds(delaySeconds);
        }
    }
}
