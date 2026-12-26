package com.mvpiq.service;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import jakarta.transaction.Transactional;
import jakarta.ws.rs.BadRequestException;
import jakarta.ws.rs.ForbiddenException;
import jakarta.ws.rs.NotFoundException;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@ApplicationScoped
public class DataRetentionHoldService {
    @Inject EntityManager entityManager;

    public record HoldItem(UUID id, UUID userId, String holdCode,
                            String createdAt, String expiresAt, boolean active) {}

    @Transactional
    public HoldItem createHold(UUID userId, String holdCode, OffsetDateTime expiresAt, UUID adminUserId) {
        if (userId == null || adminUserId == null || holdCode == null
                || !holdCode.matches("^[A-Z0-9_]{3,80}$")
                || (expiresAt != null && !expiresAt.isAfter(OffsetDateTime.now()))) {
            throw new BadRequestException("A valid user, administrator, hold code and future expiry are required.");
        }
        requireActiveAdmin(adminUserId);
        // Lock active erasure requests before the account row. Erasure processing,
        // Admin retry/review and reconciliation all serialize on the request first;
        // the account row is then locked in the same order used by those paths.
        List<?> activeErasureRequests = entityManager.createNativeQuery(
                "SELECT id FROM data_erasure_requests WHERE user_id = :userId " +
                "AND status IN ('PENDING','PROCESSING','RETRY','REVIEW_REQUIRED') ORDER BY id")
                .setParameter("userId", userId).getResultList();
        for (Object rawRequestId : activeErasureRequests) {
            entityManager.createNativeQuery(
                    "SELECT id FROM data_erasure_requests WHERE id = :requestId " +
                    "AND user_id = :userId FOR UPDATE")
                    .setParameter("requestId", rawRequestId)
                    .setParameter("userId", userId)
                    .getResultList();
        }

        // If erasure has already tombstoned the account, a hold cannot be retroactive.
        try {
            entityManager.createNativeQuery(
                    "SELECT id FROM users WHERE id = :id AND deleted_at IS NULL FOR UPDATE")
                    .setParameter("id", userId).getSingleResult();
        } catch (jakarta.persistence.NoResultException missingOrErased) {
            throw new NotFoundException("Active account record not found.");
        }

        // Once an account-erasure Storage deletion is PROCESSING or has
        // completed, a new hold cannot be applied retroactively to bytes already
        // being removed. Outbox claims take the same users-row lock first.
        long destructiveStorageWork = ((Number) entityManager.createNativeQuery(
                "SELECT (SELECT COUNT(*) FROM storage_deletion_outbox o " +
                "JOIN data_erasure_requests r ON r.id = o.erasure_request_id " +
                "WHERE r.user_id = :userId AND o.status IN ('PROCESSING','COMPLETED')) + " +
                "(SELECT COUNT(*) FROM storage_deletion_outbox o " +
                "JOIN team_match_reports mr ON (o.idempotency_key = 'MATCH_REPORT:' || CAST(mr.id AS text) OR (o.source_type = 'TEAM_MATCH_REPORT_ATTACHMENT' AND o.source_id = mr.id)) " +
                "WHERE (mr.created_by = :userId OR mr.submitted_by = :userId OR mr.confirmed_by = :userId) " +
                "AND ((o.idempotency_key = 'MATCH_REPORT:' || CAST(mr.id AS text) " +
                "AND o.status IN ('PENDING','PROCESSING','RETRY','DEAD_LETTER','COMPLETED')) " +
                "OR (o.source_type = 'TEAM_MATCH_REPORT_ATTACHMENT' " +
                "AND o.status IN ('PENDING','PROCESSING','RETRY','DEAD_LETTER'))))")
                .setParameter("userId", userId).getSingleResult()).longValue();
        if (destructiveStorageWork > 0) {
            throw new jakarta.ws.rs.WebApplicationException(
                    "A retention hold cannot be added after retention-driven Storage deletion has started.", 409);
        }

        String insertSql = expiresAt == null
                ? "INSERT INTO data_retention_holds (id, user_id, hold_code, created_at, expires_at) " +
                  "VALUES (gen_random_uuid(), :userId, :code, now(), NULL) RETURNING id"
                : "INSERT INTO data_retention_holds (id, user_id, hold_code, created_at, expires_at) " +
                  "VALUES (gen_random_uuid(), :userId, :code, now(), :expiresAt) RETURNING id";
        var insert = entityManager.createNativeQuery(insertSql)
                .setParameter("userId", userId)
                .setParameter("code", holdCode);
        if (expiresAt != null) insert.setParameter("expiresAt", expiresAt);
        UUID holdId = (UUID) insert.getSingleResult();
        audit(adminUserId, userId, "DATA_RETENTION_HOLD_CREATED", "NONE",
                expiresAt == null ? "INDEFINITE" : "UNTIL_EXPIRY", holdCode);
        return findHold(holdId);
    }

    @Transactional
    public void releaseHold(UUID holdId, UUID adminUserId) {
        if (holdId == null || adminUserId == null) throw new BadRequestException("Hold and administrator are required.");
        requireActiveAdmin(adminUserId);

        // Resolve the target without locking, then acquire locks in the same order
        // used by erasure processing: users row first, hold row second. This avoids
        // a hold-release / erasure deadlock and serializes release with the worker.
        UUID targetUserId;
        try {
            targetUserId = (UUID) entityManager.createNativeQuery(
                    "SELECT user_id FROM data_retention_holds WHERE id = :id")
                    .setParameter("id", holdId).getSingleResult();
        } catch (jakarta.persistence.NoResultException missing) {
            throw new NotFoundException("Retention hold not found.");
        }

        try {
            entityManager.createNativeQuery(
                    "SELECT id FROM users WHERE id = :id FOR UPDATE")
                    .setParameter("id", targetUserId).getSingleResult();
        } catch (jakarta.persistence.NoResultException missingUser) {
            throw new NotFoundException("Retention hold target account not found.");
        }

        Object[] row;
        try {
            row = (Object[]) entityManager.createNativeQuery(
                    "SELECT user_id, hold_code, (expires_at IS NULL OR expires_at > now()) " +
                    "FROM data_retention_holds WHERE id = :id FOR UPDATE")
                    .setParameter("id", holdId).getSingleResult();
        } catch (jakarta.persistence.NoResultException missing) {
            throw new NotFoundException("Retention hold not found.");
        }
        UUID userId = (UUID) row[0];
        if (!targetUserId.equals(userId)) {
            throw new jakarta.ws.rs.WebApplicationException("Retention hold changed during release.", 409);
        }
        String code = (String) row[1];
        boolean active = Boolean.TRUE.equals(row[2]);
        if (active) {
            entityManager.createNativeQuery(
                    "UPDATE data_retention_holds SET expires_at = now() WHERE id = :id")
                    .setParameter("id", holdId).executeUpdate();
            audit(adminUserId, userId, "DATA_RETENTION_HOLD_RELEASED",
                    "ACTIVE", "RELEASED", code);
        }
    }

    @Transactional
    public List<HoldItem> listHolds(UUID userId) {
        if (userId == null) throw new BadRequestException("User is required.");
        List<?> rows = entityManager.createNativeQuery(
                "SELECT id, user_id, hold_code, created_at::text, expires_at::text, " +
                "(expires_at IS NULL OR expires_at > now()) FROM data_retention_holds " +
                "WHERE user_id = :userId ORDER BY created_at DESC")
                .setParameter("userId", userId).getResultList();
        List<HoldItem> result = new ArrayList<>();
        for (Object raw : rows) {
            Object[] row = (Object[]) raw;
            result.add(new HoldItem((UUID) row[0], (UUID) row[1], (String) row[2],
                    (String) row[3], (String) row[4], Boolean.TRUE.equals(row[5])));
        }
        return result;
    }

    private HoldItem findHold(UUID holdId) {
        Object[] row = (Object[]) entityManager.createNativeQuery(
                "SELECT id, user_id, hold_code, created_at::text, expires_at::text, " +
                "(expires_at IS NULL OR expires_at > now()) FROM data_retention_holds WHERE id = :id")
                .setParameter("id", holdId).getSingleResult();
        return new HoldItem((UUID) row[0], (UUID) row[1], (String) row[2],
                (String) row[3], (String) row[4], Boolean.TRUE.equals(row[5]));
    }

    private void requireActiveAdmin(UUID adminUserId) {
        long admins = ((Number) entityManager.createNativeQuery(
                "SELECT COUNT(*) FROM user_roles ur JOIN roles r ON r.id = ur.role_id " +
                "JOIN users u ON u.id = ur.user_id WHERE ur.user_id = :adminId " +
                "AND upper(r.code) = 'ADMIN' AND u.status = 'ACTIVE' AND u.deleted_at IS NULL")
                .setParameter("adminId", adminUserId).getSingleResult()).longValue();
        if (admins == 0) throw new ForbiddenException("An active administrator is required.");
    }

    private void audit(UUID adminUserId, UUID userId, String action, String previous,
                       String next, String reason) {
        entityManager.createNativeQuery(
                "INSERT INTO admin_audit_log " +
                "(actor_user_id, target_user_id, action_code, role_code, previous_value, new_value, reason, created_at) " +
                "VALUES (:actor, :target, :action, 'ADMIN', :previous, :next, :reason, now())")
                .setParameter("actor", adminUserId)
                .setParameter("target", userId)
                .setParameter("action", action)
                .setParameter("previous", previous)
                .setParameter("next", next)
                .setParameter("reason", reason)
                .executeUpdate();
    }
}
