package com.mvpiq.service;

import com.mvpiq.model.StorageDeletionOutbox;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import jakarta.transaction.Transactional;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@ApplicationScoped
public class StorageDeletionOutboxService {
    @Inject EntityManager entityManager;

    public record Task(UUID id, UUID erasureRequestId, String bucket, String objectPath, int attemptCount, int maxAttempts) {}

    @Transactional
    public void enqueueMediaDeletion(UUID ownerId, UUID mediaId, String bucket, String objectPath) {
        enqueueObjectDeletion(ownerId, "MEDIA:" + mediaId, "MEDIA_ASSET", mediaId, bucket, objectPath);
    }

    @Transactional
    public void enqueueThumbnailDeletion(UUID ownerId, UUID mediaId, String bucket, String objectPath) {
        enqueueObjectDeletion(ownerId, "MEDIA_THUMBNAIL:" + mediaId, "MEDIA_THUMBNAIL", mediaId, bucket, objectPath);
    }

    @Transactional
    public void enqueueObjectDeletion(UUID ownerId, String idempotencyKey, String sourceType,
                                      UUID sourceId, String bucket, String objectPath) {
        enqueueObjectDeletion(null, ownerId, idempotencyKey, sourceType, sourceId, bucket, objectPath);
    }

    @Transactional
    public void enqueueErasureObjectDeletion(UUID erasureRequestId, UUID ownerId, String idempotencyKey,
                                             String sourceType, UUID sourceId, String bucket, String objectPath) {
        if (erasureRequestId == null) throw new IllegalArgumentException("Erasure request ID is required");
        enqueueObjectDeletion(erasureRequestId, ownerId, idempotencyKey, sourceType, sourceId, bucket, objectPath);
    }

    private void enqueueObjectDeletion(UUID erasureRequestId, UUID ownerId, String idempotencyKey,
                                       String sourceType, UUID sourceId, String bucket, String objectPath) {
        if (objectPath == null || objectPath.isBlank() || objectPath.matches("(?i)^https?://.*")
                || objectPath.startsWith("/") || objectPath.endsWith("/") || objectPath.contains("//")
                || java.util.Arrays.stream(objectPath.split("/", -1))
                        .anyMatch(segment -> segment.equals(".") || segment.equals(".."))) {
            throw new IllegalArgumentException("A normalized Storage object path is required");
        }
        if (bucket == null || !bucket.matches("[A-Za-z0-9._-]{1,100}")) {
            throw new IllegalArgumentException("A valid Storage bucket is required");
        }
        String insertSql = erasureRequestId == null
                ? "INSERT INTO storage_deletion_outbox " +
                  "(id, idempotency_key, owner_user_id, source_type, source_id, provider, bucket, object_path, " +
                  "status, attempt_count, max_attempts, next_attempt_at, created_at, updated_at) " +
                  "VALUES (gen_random_uuid(), :key, :owner, :sourceType, :source, 'SUPABASE', :bucket, :path, " +
                  "'PENDING', 0, 12, now(), now(), now()) ON CONFLICT (idempotency_key) DO NOTHING"
                : "INSERT INTO storage_deletion_outbox " +
                  "(id, idempotency_key, erasure_request_id, owner_user_id, source_type, source_id, provider, bucket, object_path, " +
                  "status, attempt_count, max_attempts, next_attempt_at, created_at, updated_at) " +
                  "VALUES (gen_random_uuid(), :key, :requestId, :owner, :sourceType, :source, 'SUPABASE', :bucket, :path, " +
                  "'PENDING', 0, 12, now(), now(), now()) ON CONFLICT (idempotency_key) DO NOTHING";
        var query = entityManager.createNativeQuery(insertSql)
                .setParameter("key", idempotencyKey)
                .setParameter("owner", ownerId)
                .setParameter("sourceType", sourceType)
                .setParameter("source", sourceId)
                .setParameter("bucket", bucket)
                .setParameter("path", objectPath);
        if (erasureRequestId != null) query.setParameter("requestId", erasureRequestId);
        query.executeUpdate();
    }

    /**
     * Claims work in one PostgreSQL statement. FOR UPDATE SKIP LOCKED prevents
     * competing workers from receiving the same task; UPDATE ... RETURNING
     * avoids a second read and closes the old select/update race.
     */
    @Transactional
    public List<Task> claimDue(int limit) {
        entityManager.createNativeQuery(
                "UPDATE storage_deletion_outbox SET status = CASE WHEN attempt_count >= max_attempts " +
                "THEN 'DEAD_LETTER' ELSE 'RETRY' END, locked_at = NULL, " +
                "next_attempt_at = now(), last_error_code = 'WORKER_LEASE_EXPIRED', updated_at = now() " +
                "WHERE status = 'PROCESSING' AND locked_at < now() - interval '10 minutes'")
                .executeUpdate();

        int batchLimit = Math.max(1, Math.min(limit, 100));
        // Acquire account locks before claiming outbox rows. Do not SKIP LOCKED
        // here: the following claim must never process an account whose lock was
        // skipped because a hold creator is currently serializing against it.
        // Hold creation uses the same users-row lock, so it either commits first
        // and is visible to the following statement, or sees PROCESSING afterward.
        entityManager.createNativeQuery(
                "SELECT u.id FROM users u WHERE EXISTS (" +
                " SELECT 1 FROM storage_deletion_outbox candidate " +
                " LEFT JOIN data_erasure_requests request ON request.id = candidate.erasure_request_id " +
                " WHERE COALESCE(request.user_id, candidate.owner_user_id) = u.id " +
                " AND candidate.status IN ('PENDING','RETRY') AND candidate.next_attempt_at <= now()) " +
                " ORDER BY (SELECT candidate.id FROM storage_deletion_outbox candidate " +
                " LEFT JOIN data_erasure_requests request ON request.id = candidate.erasure_request_id " +
                " WHERE COALESCE(request.user_id, candidate.owner_user_id) = u.id " +
                " AND candidate.status IN ('PENDING','RETRY') AND candidate.next_attempt_at <= now() " +
                " ORDER BY candidate.next_attempt_at, candidate.created_at, candidate.id LIMIT 1) " +
                " LIMIT :batch_limit FOR UPDATE")
                .setParameter("batch_limit", batchLimit)
                .getResultList();

        // This is a separate statement intentionally: under READ COMMITTED it
        // sees a hold committed while the account-lock query was waiting.
        List<?> rows = entityManager.createNativeQuery(
                "WITH due AS (" +
                " SELECT id FROM storage_deletion_outbox " +
                " WHERE status IN ('PENDING','RETRY') AND next_attempt_at <= now() " +
                " AND (erasure_request_id IS NULL OR NOT EXISTS (" +
                " SELECT 1 FROM data_erasure_requests r WHERE r.id = storage_deletion_outbox.erasure_request_id " +
                " AND (r.legal_hold = TRUE OR EXISTS (SELECT 1 FROM data_retention_holds h " +
                " WHERE h.user_id = r.user_id AND (h.expires_at IS NULL OR h.expires_at > now()))))) " +
                " ORDER BY next_attempt_at, created_at, id LIMIT :batch_limit " +
                " FOR UPDATE SKIP LOCKED" +
                ") " +
                "UPDATE storage_deletion_outbox o " +
                "SET status = 'PROCESSING', locked_at = now(), attempt_count = o.attempt_count + 1, updated_at = now() " +
                "FROM due WHERE o.id = due.id " +
                "RETURNING o.id, o.erasure_request_id, o.bucket, o.object_path, o.attempt_count, o.max_attempts")
                .setParameter("batch_limit", batchLimit)
                .getResultList();

        List<Task> tasks = new ArrayList<>();
        for (Object raw : rows) {
            Object[] row = (Object[]) raw;
            tasks.add(new Task((UUID) row[0], (UUID) row[1], (String) row[2], (String) row[3],
                    ((Number) row[4]).intValue(), ((Number) row[5]).intValue()));
        }
        return tasks;
    }

    @Transactional
    public boolean isErasureOnHold(UUID erasureRequestId) {
        if (erasureRequestId == null) return false;
        Number count = (Number) entityManager.createNativeQuery(
                "SELECT COUNT(*) FROM data_erasure_requests r WHERE r.id = :id AND (" +
                "r.legal_hold = TRUE OR EXISTS (SELECT 1 FROM data_retention_holds h " +
                "WHERE h.user_id = r.user_id AND (h.expires_at IS NULL OR h.expires_at > now())))")
                .setParameter("id", erasureRequestId).getSingleResult();
        return count != null && count.longValue() > 0;
    }

    @Transactional
    public void pauseForLegalHold(UUID taskId) {
        entityManager.createNativeQuery(
                "UPDATE storage_deletion_outbox SET status = 'RETRY', locked_at = NULL, " +
                "next_attempt_at = now() + interval '1 hour', last_error_code = 'LEGAL_HOLD_ACTIVE', updated_at = now() " +
                "WHERE id = :id AND status = 'PROCESSING'")
                .setParameter("id", taskId).executeUpdate();
    }

    @Transactional
    public void markCompleted(UUID id) {
        StorageDeletionOutbox item = entityManager.find(StorageDeletionOutbox.class, id);
        if (item == null) return;
        item.status = "COMPLETED";
        item.completedAt = OffsetDateTime.now();
        item.lockedAt = null;
        item.lastErrorCode = null;
        // A completed task no longer needs the original Storage path or ownership
        // metadata. Keep a one-way digest for operational correlation only.
        item.objectPath = "deleted:sha256:" + sha256(item.objectPath);
        item.ownerUserId = null;
        item.sourceId = null;
    }

    private String sha256(String value) {
        try {
            byte[] digest = java.security.MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return java.util.HexFormat.of().formatHex(digest);
        } catch (java.security.NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is unavailable.", impossible);
        }
    }

    @Transactional
    public void markFailed(UUID id, int attemptCount, int maxAttempts, String errorCode) {
        StorageDeletionOutbox item = entityManager.find(StorageDeletionOutbox.class, id);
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

    @Transactional
    public long countDeadLetters() {
        return ((Number) entityManager.createNativeQuery(
                "SELECT COUNT(*) FROM storage_deletion_outbox WHERE status = 'DEAD_LETTER'")
                .getSingleResult()).longValue();
    }
}
