package com.mvpiq.service;

import com.mvpiq.model.User;
import com.mvpiq.repositories.UserRepository;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import jakarta.persistence.NoResultException;
import jakarta.transaction.Transactional;
import jakarta.ws.rs.ForbiddenException;
import jakarta.ws.rs.NotFoundException;
import java.util.UUID;
import java.util.ArrayList;
import java.util.List;

@ApplicationScoped
public class AccountErasureService {
    @Inject EntityManager entityManager;
    @Inject UserRepository users;

    /**
     * Starts an account-erasure request for the authenticated account only.
     * Access is suspended in the same transaction so already-issued JWTs are
     * rejected by UserRoleIdentityAugmentor on their next request.
     */
    public record ErasureReviewItem(UUID requestId, UUID userId, String reasonCode,
                                    String requestedAt, int attempts, boolean legalHold,
                                    boolean manualReviewRequired, long unresolvedPrivateAssets,
                                    long retainedSharedRecords, long authoredMessages,
                                    long createdOrganizations) {}

    @Transactional
    public List<ErasureReviewItem> listReviewRequired() {
        List<?> rows = entityManager.createNativeQuery(
                "SELECT r.id, r.user_id, r.review_reason_code, r.requested_at::text, r.attempt_count, " +
                "r.legal_hold, r.manual_review_required, " +
                "((SELECT COUNT(*) FROM media_assets m WHERE m.owner_id = r.user_id) + " +
                "(SELECT COUNT(*) FROM users u WHERE u.id = r.user_id AND COALESCE(u.avatar_url, '') <> '') + " +
                "(SELECT COUNT(*) FROM creator_certifications c WHERE c.user_id = r.user_id AND COALESCE(c.cert_doc_url, '') <> '') + " +
                "(SELECT COUNT(*) FROM player_cv_highlights h JOIN player_cv cv ON cv.id = h.cv_id " +
                " WHERE cv.player_id = r.user_id AND COALESCE(h.thumbnail_url, '') <> '') + " +
                "(SELECT COUNT(*) FROM shot_events se JOIN workout_sessions ws ON ws.id = se.workout_session_id " +
                " WHERE ws.player_id = r.user_id AND se.video_clip_path IS NOT NULL) + " +
                "(SELECT COUNT(*) FROM team_match_reports mr WHERE " +
                " (mr.created_by = r.user_id OR mr.submitted_by = r.user_id OR mr.confirmed_by = r.user_id) " +
                " AND (COALESCE(mr.official_report_path, '') <> '' OR COALESCE(mr.official_report_url, '') <> ''))) AS unresolved_assets, " +
                "((SELECT COUNT(*) FROM guardian_relationships gr WHERE gr.athlete_user_id = r.user_id OR gr.guardian_user_id = r.user_id) + " +
                "(SELECT COUNT(*) FROM events e WHERE e.creator_id = r.user_id) + " +
                "(SELECT COUNT(*) FROM official_feed_items fi WHERE fi.author_id = r.user_id) + " +
                "(SELECT COUNT(*) FROM team_matches tm WHERE tm.created_by = r.user_id) + " +
                "(SELECT COUNT(*) FROM team_match_reports mr WHERE mr.created_by = r.user_id OR mr.submitted_by = r.user_id OR mr.confirmed_by = r.user_id) + " +
                "(SELECT COUNT(*) FROM team_match_callups tc WHERE tc.created_by = r.user_id OR tc.published_by = r.user_id) + " +
                "(SELECT COUNT(*) FROM team_match_callup_audits ta WHERE ta.actor_id = r.user_id) + " +
                "(SELECT COUNT(*) FROM team_match_report_events tre WHERE tre.actor_id = r.user_id) + " +
                "(SELECT COUNT(*) FROM creator_revenue_share crs WHERE crs.creator_id = r.user_id) + (SELECT COUNT(*) FROM consent_records cr WHERE cr.subject_user_id = r.user_id OR cr.trainer_user_id = r.user_id OR cr.event_by = r.user_id) + (SELECT COUNT(*) FROM data_retention_holds dh WHERE dh.user_id = r.user_id) + (SELECT COUNT(*) FROM admin_audit_log al WHERE al.actor_user_id = r.user_id OR al.target_user_id = r.user_id)) AS retained_shared_records, " +
                "(SELECT COUNT(*) FROM messages msg WHERE msg.sender_id = r.user_id) AS authored_messages, " +
                "(SELECT COUNT(*) FROM organizations org WHERE org.created_by = r.user_id) AS created_organizations " +
                "FROM data_erasure_requests r WHERE r.status = 'REVIEW_REQUIRED' ORDER BY r.requested_at")
                .getResultList();
        List<ErasureReviewItem> result = new ArrayList<>();
        for (Object raw : rows) {
            Object[] row = (Object[]) raw;
            result.add(new ErasureReviewItem((UUID) row[0], (UUID) row[1], (String) row[2],
                    (String) row[3], ((Number) row[4]).intValue(), Boolean.TRUE.equals(row[5]),
                    Boolean.TRUE.equals(row[6]), ((Number) row[7]).longValue(),
                    ((Number) row[8]).longValue(), ((Number) row[9]).longValue(),
                    ((Number) row[10]).longValue()));
        }
        return result;
    }

    @Transactional
    public void retryDeadLetterStorage(UUID requestId, UUID adminUserId) {
        if (requestId == null || adminUserId == null) {
            throw new jakarta.ws.rs.BadRequestException("Request and administrator are required.");
        }
        long admins = ((Number) entityManager.createNativeQuery(
                "SELECT COUNT(*) FROM user_roles ur JOIN roles r ON r.id = ur.role_id " +
                "JOIN users u ON u.id = ur.user_id WHERE ur.user_id = :adminId " +
                "AND upper(r.code) = 'ADMIN' AND u.status = 'ACTIVE' AND u.deleted_at IS NULL")
                .setParameter("adminId", adminUserId).getSingleResult()).longValue();
        if (admins == 0) throw new ForbiddenException("An active administrator is required.");

        Object[] request = (Object[]) entityManager.createNativeQuery(
                "SELECT status, legal_hold, manual_review_required, user_id FROM data_erasure_requests WHERE id = :id FOR UPDATE")
                .setParameter("id", requestId).getSingleResult();
        UUID targetUserId = (UUID) request[3];
        lockErasureTargetUser(targetUserId);
        long activeHolds = ((Number) entityManager.createNativeQuery(
                "SELECT COUNT(*) FROM data_retention_holds WHERE user_id = :userId " +
                "AND (expires_at IS NULL OR expires_at > now())")
                .setParameter("userId", targetUserId).getSingleResult()).longValue();
        if (!"REVIEW_REQUIRED".equals(request[0]) || Boolean.TRUE.equals(request[1]) || activeHolds > 0) {
            throw new jakarta.ws.rs.WebApplicationException("Request is not eligible for Storage retry.", 409);
        }
        int reset = entityManager.createNativeQuery(
                "UPDATE storage_deletion_outbox SET status = 'RETRY', attempt_count = 0, " +
                "next_attempt_at = now(), locked_at = NULL, last_error_code = NULL, updated_at = now() " +
                "WHERE erasure_request_id = :id AND status = 'DEAD_LETTER'")
                .setParameter("id", requestId).executeUpdate();
        if (reset == 0) throw new jakarta.ws.rs.WebApplicationException("No dead-letter Storage task exists.", 409);

        entityManager.createNativeQuery(
                "UPDATE data_erasure_requests SET status = 'PROCESSING', next_attempt_at = now(), " +
                "review_reason_code = CASE WHEN manual_review_required THEN 'SHARED_OR_UNMAPPED_DATA_REQUIRES_REVIEW' ELSE NULL END, " +
                "updated_at = now() WHERE id = :id")
                .setParameter("id", requestId).executeUpdate();
        recordAdminAction(adminUserId, (UUID) request[3], "ACCOUNT_ERASURE_STORAGE_RETRY",
                "REVIEW_REQUIRED", "PROCESSING", "STORAGE_DEAD_LETTER_RETRY");
    }

    @Transactional
    public void retryErasureWorker(UUID requestId, UUID adminUserId) {
        if (requestId == null || adminUserId == null) {
            throw new jakarta.ws.rs.BadRequestException("Request and administrator are required.");
        }
        long admins = ((Number) entityManager.createNativeQuery(
                "SELECT COUNT(*) FROM user_roles ur JOIN roles r ON r.id = ur.role_id " +
                "JOIN users u ON u.id = ur.user_id WHERE ur.user_id = :adminId " +
                "AND upper(r.code) = 'ADMIN' AND u.status = 'ACTIVE' AND u.deleted_at IS NULL")
                .setParameter("adminId", adminUserId).getSingleResult()).longValue();
        if (admins == 0) throw new ForbiddenException("An active administrator is required.");

        Object[] request = (Object[]) entityManager.createNativeQuery(
                "SELECT status, legal_hold, review_reason_code, manual_review_required, user_id " +
                "FROM data_erasure_requests WHERE id = :id FOR UPDATE")
                .setParameter("id", requestId).getSingleResult();
        lockErasureTargetUser((UUID) request[4]);
        long activeHolds = ((Number) entityManager.createNativeQuery(
                "SELECT COUNT(*) FROM data_retention_holds WHERE user_id = :userId " +
                "AND (expires_at IS NULL OR expires_at > now())")
                .setParameter("userId", request[4]).getSingleResult()).longValue();
        if (!"REVIEW_REQUIRED".equals(request[0])
                || !"ERASURE_WORKER_MAX_ATTEMPTS".equals(request[2])
                || Boolean.TRUE.equals(request[1]) || Boolean.TRUE.equals(request[3])
                || activeHolds > 0) {
            throw new jakarta.ws.rs.WebApplicationException("Request is not eligible for worker retry.", 409);
        }
        entityManager.createNativeQuery(
                "UPDATE data_erasure_requests SET status = CASE WHEN inventory_completed_at IS NULL " +
                "THEN 'RETRY' ELSE 'PROCESSING' END, attempt_count = 0, next_attempt_at = now(), " +
                "started_at = NULL, last_error_code = NULL, review_reason_code = NULL, updated_at = now() " +
                "WHERE id = :id")
                .setParameter("id", requestId).executeUpdate();
        recordAdminAction(adminUserId, (UUID) request[4], "ACCOUNT_ERASURE_WORKER_RETRY",
                "REVIEW_REQUIRED", "RETRY_OR_PROCESSING", "ERASURE_WORKER_MAX_ATTEMPTS");
    }

    @Transactional
    public void completeManualReview(UUID requestId, UUID adminUserId, String reviewNotes) {
        if (requestId == null || adminUserId == null || reviewNotes == null
                || !reviewNotes.matches("^[A-Z0-9_]{3,80}$")) {
            throw new jakarta.ws.rs.BadRequestException("A request ID and non-personal review code are required.");
        }
        long admins = ((Number) entityManager.createNativeQuery(
                "SELECT COUNT(*) FROM user_roles ur JOIN roles r ON r.id = ur.role_id " +
                "JOIN users u ON u.id = ur.user_id WHERE ur.user_id = :adminId " +
                "AND upper(r.code) = 'ADMIN' AND u.status = 'ACTIVE' AND u.deleted_at IS NULL")
                .setParameter("adminId", adminUserId).getSingleResult()).longValue();
        if (admins == 0) throw new ForbiddenException("An active administrator is required.");

        Object[] request = (Object[]) entityManager.createNativeQuery(
                "SELECT status, legal_hold, user_id, manual_review_required FROM data_erasure_requests WHERE id = :id FOR UPDATE")
                .setParameter("id", requestId).getSingleResult();
        if (!"REVIEW_REQUIRED".equals(request[0]) || !Boolean.TRUE.equals(request[3])) {
            throw new jakarta.ws.rs.WebApplicationException("Erasure request is not awaiting manual data review.", 409);
        }
        UUID targetUserId = (UUID) request[2];
        lockErasureTargetUser(targetUserId);
        long activeHolds = ((Number) entityManager.createNativeQuery(
                "SELECT COUNT(*) FROM data_retention_holds WHERE user_id = :userId " +
                "AND (expires_at IS NULL OR expires_at > now())")
                .setParameter("userId", targetUserId).getSingleResult()).longValue();
        if (Boolean.TRUE.equals(request[1]) || activeHolds > 0) {
            throw new ForbiddenException("A legal hold must be formally lifted before completing erasure.");
        }
        long unresolvedAssets = ((Number) entityManager.createNativeQuery(
                "SELECT " +
                "(SELECT COUNT(*) FROM media_assets WHERE owner_id = :userId) + " +
                "(SELECT COUNT(*) FROM users WHERE id = :userId AND COALESCE(avatar_url, '') <> '') + " +
                "(SELECT COUNT(*) FROM creator_certifications WHERE user_id = :userId AND COALESCE(cert_doc_url, '') <> '') + " +
                "(SELECT COUNT(*) FROM player_cv_highlights h JOIN player_cv cv ON cv.id = h.cv_id " +
                "WHERE cv.player_id = :userId AND COALESCE(h.thumbnail_url, '') <> '') + " +
                "(SELECT COUNT(*) FROM shot_events se JOIN workout_sessions ws ON ws.id = se.workout_session_id " +
                "WHERE ws.player_id = :userId AND se.video_clip_path IS NOT NULL) + " +
                "(SELECT COUNT(*) FROM team_match_reports r WHERE " +
                "(r.created_by = :userId OR r.submitted_by = :userId OR r.confirmed_by = :userId) " +
                "AND (COALESCE(r.official_report_path, '') <> '' OR COALESCE(r.official_report_url, '') <> ''))")
                .setParameter("userId", targetUserId).getSingleResult()).longValue();
        if (unresolvedAssets > 0) {
            throw new jakarta.ws.rs.WebApplicationException(
                    "Unmapped private assets must be deleted or explicitly resolved before closure.", 409);
        }
        // Do not begin account-data cleanup while any Storage deletion task
        // remains pending, processing, retryable or dead-lettered. This check
        // precedes every DELETE, rather than relying only on transaction rollback.
        long outstanding = ((Number) entityManager.createNativeQuery(
                "SELECT COUNT(*) FROM storage_deletion_outbox WHERE erasure_request_id = :id " +
                "AND status IN ('PENDING','PROCESSING','RETRY','DEAD_LETTER')")
                .setParameter("id", requestId).getSingleResult()).longValue();
        if (outstanding > 0) {
            throw new jakarta.ws.rs.WebApplicationException(
                    "Storage deletion work must be reconciled before review can be completed.", 409);
        }

        // The last player/workout records are removed only after the reviewer
        // has confirmed all legacy clip paths are gone.
        entityManager.createNativeQuery("DELETE FROM player_cv WHERE player_id = :userId")
                .setParameter("userId", targetUserId).executeUpdate();
        entityManager.createNativeQuery("DELETE FROM creator_certifications WHERE user_id = :userId")
                .setParameter("userId", targetUserId).executeUpdate();
        entityManager.createNativeQuery("DELETE FROM workout_sessions WHERE player_id = :userId")
                .setParameter("userId", targetUserId).executeUpdate();
        entityManager.createNativeQuery("DELETE FROM players WHERE id = :userId")
                .setParameter("userId", targetUserId).executeUpdate();
        entityManager.createNativeQuery(
                "DELETE FROM athlete_profiles ap WHERE ap.user_id = :userId " +
                "AND NOT EXISTS (SELECT 1 FROM guardian_relationships gr WHERE gr.athlete_user_id = ap.user_id)")
                .setParameter("userId", targetUserId).executeUpdate();
        entityManager.createNativeQuery(
                "UPDATE data_erasure_requests SET status = 'COMPLETED', completed_at = now(), " +
                "reviewed_by_user_id = :adminId, reviewed_at = now(), review_notes = :notes, " +
                "user_id = NULL, pseudonym_id = COALESCE(pseudonym_id, gen_random_uuid()), " +
                "review_reason_code = NULL, updated_at = now() WHERE id = :id")
                .setParameter("adminId", adminUserId)
                .setParameter("notes", reviewNotes)
                .setParameter("id", requestId).executeUpdate();
        recordAdminAction(adminUserId, targetUserId, "ACCOUNT_ERASURE_MANUAL_REVIEW_COMPLETED",
                "REVIEW_REQUIRED", "COMPLETED", reviewNotes);
    }

    private void lockErasureTargetUser(UUID targetUserId) {
        if (targetUserId == null) {
            throw new jakarta.ws.rs.WebApplicationException("Erasure target is no longer available.", 409);
        }
        try {
            entityManager.createNativeQuery("SELECT id FROM users WHERE id = :id FOR UPDATE")
                    .setParameter("id", targetUserId).getSingleResult();
        } catch (NoResultException missing) {
            throw new jakarta.ws.rs.WebApplicationException("Erasure target is no longer available.", 409);
        }
    }

    private void recordAdminAction(UUID adminUserId, UUID targetUserId, String actionCode,
                                   String previousValue, String newValue, String reason) {
        entityManager.createNativeQuery(
                "INSERT INTO admin_audit_log " +
                "(actor_user_id, target_user_id, action_code, role_code, previous_value, new_value, reason, created_at) " +
                "VALUES (:actor, :target, :action, 'ADMIN', :previous, :next, :reason, now())")
                .setParameter("actor", adminUserId)
                .setParameter("target", targetUserId)
                .setParameter("action", actionCode)
                .setParameter("previous", previousValue)
                .setParameter("next", newValue)
                .setParameter("reason", reason)
                .executeUpdate();
    }

    @Transactional
    public String getRequestStatus(UUID requestId) {
        try {
            return (String) entityManager.createNativeQuery(
                    "SELECT status FROM data_erasure_requests WHERE id = :id")
                    .setParameter("id", requestId).getSingleResult();
        } catch (NoResultException missing) {
            throw new NotFoundException("Erasure request not found.");
        }
    }

    @Transactional
    public UUID requestOwnAccountErasure(UUID userId) {
        if (userId == null) throw new ForbiddenException("Authenticated account is required");
        User user = users.findById(userId);
        if (user == null) throw new NotFoundException("Account not found");
        try {
            UUID existing = (UUID) entityManager.createNativeQuery(
                    "SELECT id FROM data_erasure_requests WHERE user_id = :userId AND request_type = 'ACCOUNT' " +
                    "AND status IN ('PENDING','PROCESSING','RETRY','REVIEW_REQUIRED','COMPLETED') " +
                    "ORDER BY requested_at DESC LIMIT 1")
                    .setParameter("userId", userId).getSingleResult();
            return existing;
        } catch (NoResultException noExistingRequest) {
            if (user.getDeletedAt() != null || !"ACTIVE".equals(user.getStatus())) {
                throw new ForbiddenException("Account is already inactive and has no recoverable erasure request.");
            }
        }

        boolean admin = ((Number) entityManager.createNativeQuery(
                "SELECT COUNT(*) FROM user_roles ur JOIN roles r ON r.id = ur.role_id " +
                "WHERE ur.user_id = :userId AND upper(r.code) = 'ADMIN'")
                .setParameter("userId", userId).getSingleResult()).longValue() > 0;
        if (admin) {
            long activeAdmins = ((Number) entityManager.createNativeQuery(
                    "SELECT COUNT(DISTINCT u.id) FROM users u " +
                    "JOIN user_roles ur ON ur.user_id = u.id JOIN roles r ON r.id = ur.role_id " +
                    "WHERE upper(r.code) = 'ADMIN' AND u.status = 'ACTIVE' AND u.deleted_at IS NULL")
                    .getSingleResult()).longValue();
            if (activeAdmins <= 1) {
                throw new ForbiddenException("The last active administrator cannot close their account.");
            }
        }

        UUID requestId;
        try {
            requestId = (UUID) entityManager.createNativeQuery(
                    "INSERT INTO data_erasure_requests " +
                    "(id, user_id, request_type, status, pseudonym_id, requested_at, next_attempt_at, created_at, updated_at) " +
                    "VALUES (gen_random_uuid(), :userId, 'ACCOUNT', 'PENDING', gen_random_uuid(), now(), now(), now(), now()) " +
                    "ON CONFLICT (user_id) WHERE request_type = 'ACCOUNT' " +
                    "AND status IN ('PENDING','PROCESSING','RETRY') DO NOTHING RETURNING id")
                    .setParameter("userId", userId).getSingleResult();
        } catch (NoResultException existingRequest) {
            requestId = (UUID) entityManager.createNativeQuery(
                    "SELECT id FROM data_erasure_requests WHERE user_id = :userId AND request_type = 'ACCOUNT' " +
                    "AND status IN ('PENDING','PROCESSING','RETRY','REVIEW_REQUIRED') " +
                    "ORDER BY requested_at DESC LIMIT 1")
                    .setParameter("userId", userId).getSingleResult();
        }

        entityManager.createNativeQuery(
                "UPDATE users SET status = 'SUSPENDED', public_profile = FALSE, " +
                "deleted_at = COALESCE(deleted_at, now()), updated_at = now() " +
                "WHERE id = :userId")
                .setParameter("userId", userId).executeUpdate();
        return requestId;
    }
}
