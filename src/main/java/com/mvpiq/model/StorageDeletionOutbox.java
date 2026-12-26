package com.mvpiq.model;

import jakarta.persistence.*;
import java.time.OffsetDateTime;
import java.util.UUID;

@Entity
@Table(name = "storage_deletion_outbox")
public class StorageDeletionOutbox {
    @Id
    @GeneratedValue
    public UUID id;

    @Column(name = "idempotency_key", nullable = false, unique = true, length = 200)
    public String idempotencyKey;

    @Column(name = "erasure_request_id")
    public UUID erasureRequestId;

    @Column(name = "owner_user_id")
    public UUID ownerUserId;

    @Column(name = "source_type", nullable = false, length = 40)
    public String sourceType;

    @Column(name = "source_id")
    public UUID sourceId;

    @Column(nullable = false, length = 30)
    public String provider;

    @Column(nullable = false, length = 100)
    public String bucket;

    @Column(name = "object_path", nullable = false, columnDefinition = "TEXT")
    public String objectPath;

    @Column(nullable = false, length = 24)
    public String status = "PENDING";

    @Column(name = "attempt_count", nullable = false)
    public int attemptCount;

    @Column(name = "max_attempts", nullable = false)
    public int maxAttempts = 12;

    @Column(name = "next_attempt_at", nullable = false)
    public OffsetDateTime nextAttemptAt;

    @Column(name = "locked_at")
    public OffsetDateTime lockedAt;

    @Column(name = "last_error_code", length = 80)
    public String lastErrorCode;

    @Column(name = "created_at", nullable = false)
    public OffsetDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    public OffsetDateTime updatedAt;

    @Column(name = "completed_at")
    public OffsetDateTime completedAt;

    @PrePersist
    void onCreate() {
        OffsetDateTime now = OffsetDateTime.now();
        if (createdAt == null) createdAt = now;
        if (updatedAt == null) updatedAt = now;
        if (nextAttemptAt == null) nextAttemptAt = now;
    }

    @PreUpdate
    void onUpdate() {
        updatedAt = OffsetDateTime.now();
    }
}
