package com.mvpiq.service;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import com.mvpiq.service.SupabaseStorageService.StorageObjectLocation;
import java.util.List;
import java.util.Optional;
import jakarta.persistence.NoResultException;
import jakarta.transaction.Transactional;
import org.jboss.logging.Logger;
import java.util.UUID;

@ApplicationScoped
public class AccountErasureProcessor {
    private static final Logger LOG = Logger.getLogger(AccountErasureProcessor.class);
    @Inject EntityManager entityManager;
    @Inject SupabaseStorageService storageService;
    @Inject StorageDeletionOutboxService deletionOutbox;

    @Transactional
    public void process(UUID requestId) {
        Object[] request;
        try {
            request = (Object[]) entityManager.createNativeQuery(
                    "SELECT user_id, legal_hold FROM data_erasure_requests WHERE id = :id FOR UPDATE")
                    .setParameter("id", requestId).getSingleResult();
        } catch (NoResultException missing) {
            return;
        }
        UUID userId = (UUID) request[0];
        boolean legalHold = Boolean.TRUE.equals(request[1]) || count(
                "SELECT COUNT(*) FROM data_retention_holds WHERE user_id = :userId " +
                "AND (expires_at IS NULL OR expires_at > now())", userId) > 0;

        if (legalHold) {
            entityManager.createNativeQuery(
                    "UPDATE data_erasure_requests SET status = 'REVIEW_REQUIRED', " +
                    "review_reason_code = 'LEGAL_HOLD_ACTIVE', updated_at = now() WHERE id = :id")
                    .setParameter("id", requestId).executeUpdate();
            return;
        }

        // Revoke every active consent grant connected to the account, including
        // guardian-mediated grants, by appending an immutable ledger event.
        entityManager.createNativeQuery(
                "WITH latest AS (" +
                " SELECT DISTINCT ON (subject_user_id, consent_type, evidence_reference, trainer_user_id, guardian_relationship_id) " +
                " subject_user_id, consent_type, policy_version, status, guardian_relationship_id, " +
                " evidence_reference, trainer_user_id " +
                " FROM consent_records " +
                " ORDER BY subject_user_id, consent_type, evidence_reference, trainer_user_id, guardian_relationship_id, " +
                " occurred_at DESC, created_at DESC, id DESC" +
                ") " +
                "INSERT INTO consent_records (id, subject_user_id, consent_type, policy_version, status, event_by, " +
                "guardian_relationship_id, source, evidence_reference, occurred_at, created_at, trainer_user_id) " +
                "SELECT gen_random_uuid(), l.subject_user_id, l.consent_type, l.policy_version, 'REVOKED', :userId, " +
                "l.guardian_relationship_id, 'ACCOUNT_ERASURE', l.evidence_reference, now(), now(), l.trainer_user_id " +
                "FROM latest l WHERE l.status = 'GRANTED' AND (" +
                "l.subject_user_id = :userId OR l.trainer_user_id = :userId OR " +
                "l.guardian_relationship_id IN (SELECT id FROM guardian_relationships " +
                "WHERE athlete_user_id = :userId OR guardian_user_id = :userId))")
                .setParameter("userId", userId).executeUpdate();

        // End any safeguarding relationship involving the closed account while
        // retaining its minimal historical row for consent/audit referential integrity.
        entityManager.createNativeQuery(
                "UPDATE guardian_relationships SET status = 'REVOKED', verification_reference = NULL, " +
                "rejection_reason = NULL, " +
                "verified_by = CASE WHEN verified_by = :userId THEN NULL ELSE verified_by END, " +
                "verified_at = CASE WHEN verified_by = :userId THEN NULL ELSE verified_at END, " +
                "accepted_by = CASE WHEN accepted_by = :userId THEN NULL ELSE accepted_by END, " +
                "rejected_by = CASE WHEN rejected_by = :userId THEN NULL ELSE rejected_by END, " +
                "updated_at = now() WHERE athlete_user_id = :userId OR guardian_user_id = :userId")
                .setParameter("userId", userId).executeUpdate();

        // Disable any public CV link before processing the account's data.
        entityManager.createNativeQuery(
                "UPDATE player_cv SET share_enabled = FALSE, share_token = NULL, public_slug = NULL, " +
                "public_updated_at = now(), updated_at = now() WHERE player_id = :userId")
                .setParameter("userId", userId).executeUpdate();

        int avatarUnmapped = enqueueUrlAssets(userId, requestId,
                "SELECT id, avatar_url FROM users WHERE id = :userId AND COALESCE(avatar_url, '') <> ''",
                "users", "avatar_url", "AVATAR", "ACCOUNT_AVATAR");
        int certUnmapped = enqueueUrlAssets(userId, requestId,
                "SELECT id, cert_doc_url FROM creator_certifications WHERE user_id = :userId AND COALESCE(cert_doc_url, '') <> ''",
                "creator_certifications", "cert_doc_url", "CERT_DOCUMENT", "CERTIFICATION_DOCUMENT");
        int cvThumbUnmapped = enqueueUrlAssets(userId, requestId,
                "SELECT h.id, h.thumbnail_url FROM player_cv_highlights h " +
                "JOIN player_cv cv ON cv.id = h.cv_id WHERE cv.player_id = :userId " +
                "AND COALESCE(h.thumbnail_url, '') <> ''",
                "player_cv_highlights", "thumbnail_url", "CV_THUMBNAIL", "CV_HIGHLIGHT_THUMBNAIL");

        // Resolve and enqueue Supabase media-asset thumbnail derivatives before
        // clearing their references. External URLs are detached; unknown
        // Storage URLs remain for manual review instead of being orphaned.
        List<?> thumbnailRows = entityManager.createNativeQuery(
                "SELECT id, thumbnail_url FROM media_assets WHERE owner_id = :userId " +
                "AND thumbnail_url IS NOT NULL AND length(trim(thumbnail_url)) > 0")
                .setParameter("userId", userId).getResultList();
        for (Object raw : thumbnailRows) {
            Object[] row = (Object[]) raw;
            UUID mediaId = (UUID) row[0];
            String thumbnailUrl = (String) row[1];
            Optional<StorageObjectLocation> location = storageService.parseStorageObjectLocation(thumbnailUrl);
            if (location.isPresent()) {
                StorageObjectLocation object = location.get();
                deletionOutbox.enqueueErasureObjectDeletion(requestId, userId,
                        "ERASURE:" + requestId + ":MEDIA_THUMBNAIL:" + mediaId,
                        "MEDIA_THUMBNAIL", mediaId, object.bucket(), object.objectPath());
                entityManager.createNativeQuery("UPDATE media_assets SET thumbnail_url = NULL WHERE id = :id")
                        .setParameter("id", mediaId).executeUpdate();
            } else if (thumbnailUrl.matches("(?i)^https?://.*")
                    && !thumbnailUrl.toLowerCase().contains("/storage/v1/object/")) {
                entityManager.createNativeQuery("UPDATE media_assets SET thumbnail_url = NULL WHERE id = :id")
                        .setParameter("id", mediaId).executeUpdate();
            }
        }

        // Queue object deletion before clearing any database reference. The
        // outbox row and metadata scrubbing are committed atomically.
        entityManager.createNativeQuery(
                "INSERT INTO storage_deletion_outbox " +
                "(id, idempotency_key, erasure_request_id, owner_user_id, source_type, source_id, provider, bucket, object_path, " +
                "status, attempt_count, max_attempts, next_attempt_at, created_at, updated_at) " +
                "SELECT gen_random_uuid(), 'ERASURE:' || :requestId::text || ':MEDIA:' || m.id::text, " +
                ":requestId, :userId, 'ACCOUNT_ERASURE', m.id, 'SUPABASE', COALESCE(m.storage_bucket, 'videos'), " +
                "m.storage_path, 'PENDING', 0, 12, now(), now(), now() " +
                "FROM media_assets m WHERE m.owner_id = :userId AND upper(COALESCE(m.storage_provider, '')) = 'SUPABASE' " +
                "AND m.storage_path IS NOT NULL AND length(trim(m.storage_path)) > 0 AND m.storage_path !~* '^https?://' " +
                "AND m.storage_path !~ '(^/|//|(^|/)\\.\\.?(/|$)|/$)' " +
                "AND COALESCE(m.storage_bucket, 'videos') ~ '^[A-Za-z0-9._-]{1,100}
                "ON CONFLICT (idempotency_key) DO NOTHING")
                .setParameter("requestId", requestId)
                .setParameter("userId", userId)
                .executeUpdate();

        long unsupportedMedia = count(
                "SELECT COUNT(*) FROM media_assets WHERE owner_id = :userId AND (" +
                "(storage_path IS NOT NULL AND (upper(COALESCE(storage_provider, '')) <> 'SUPABASE' OR storage_path ~* '^https?://' " +
                "OR storage_path ~ '(^/|//|(^|/)\\.\\.?(/|$)|/$)' " +
                "OR NOT (COALESCE(storage_bucket, 'videos') ~ '^[A-Za-z0-9._-]{1,100}
                "OR (upper(COALESCE(storage_provider, '')) = 'SUPABASE' AND storage_path IS NULL AND COALESCE(storage_url, '') <> '') " +
                "OR (upper(COALESCE(storage_provider, '')) <> 'SUPABASE' AND COALESCE(storage_url, '') <> '') " +
                "OR thumbnail_url IS NOT NULL)", userId);
        long avatarToReview = count("SELECT COUNT(*) FROM users WHERE id = :userId AND COALESCE(avatar_url, '') <> ''", userId);
        long creatorCertDocs = count("SELECT COUNT(*) FROM creator_certifications WHERE user_id = :userId AND COALESCE(cert_doc_url, '') <> ''", userId);
        long cvThumbsToReview = count(
                "SELECT COUNT(*) FROM player_cv_highlights h JOIN player_cv cv ON cv.id = h.cv_id " +
                "WHERE cv.player_id = :userId AND COALESCE(h.thumbnail_url, '') <> ''", userId);
        long shotClips = count(
                "SELECT COUNT(*) FROM shot_events se JOIN workout_sessions ws ON ws.id = se.workout_session_id " +
                "WHERE ws.player_id = :userId AND se.video_clip_path IS NOT NULL", userId);
        long messagesToReview = count("SELECT COUNT(*) FROM messages WHERE sender_id = :userId", userId);
        long organizationsToReview = count("SELECT COUNT(*) FROM organizations WHERE created_by = :userId", userId);

        // Only clear a Storage path after its exact object coordinates have been
        // durably enqueued. Unknown providers, URL-shaped paths and thumbnails
        // remain visible to the manual-review queue instead of being orphaned.
        entityManager.createNativeQuery(
                "UPDATE media_assets SET owner_id = NULL, title = 'Removed media', description = NULL, " +
                "visibility = 'PRIVATE', storage_url = '', storage_path = NULL, external_url = NULL " +
                "WHERE owner_id = :userId AND upper(COALESCE(storage_provider, '')) = 'SUPABASE' " +
                "AND storage_path IS NOT NULL AND length(trim(storage_path)) > 0 AND storage_path !~* '^https?://' " +
                "AND storage_path !~ '(^/|//|(^|/)\\.\\.?(/|$)|/$)' " +
                "AND COALESCE(storage_bucket, 'videos') ~ '^[A-Za-z0-9._-]{1,100}
                .setParameter("userId", userId).executeUpdate();
        entityManager.createNativeQuery(
                "UPDATE media_assets SET owner_id = NULL, title = 'Removed media', description = NULL, " +
                "visibility = 'PRIVATE', external_url = NULL " +
                "WHERE owner_id = :userId AND storage_path IS NULL AND COALESCE(storage_url, '') = '' " +
                "AND thumbnail_url IS NULL")
                .setParameter("userId", userId).executeUpdate();

        // Remove account-owned operational/profile data. Shared competition,
        // conversation, consent and audit records are deliberately preserved.
        delete("DELETE FROM trainer_athlete_assignments WHERE trainer_user_id = :userId", userId);
        delete("DELETE FROM training_program_assignments WHERE athlete_user_id = :userId OR trainer_user_id = :userId", userId);
        delete("DELETE FROM training_program_interest_requests WHERE athlete_user_id = :userId OR trainer_user_id = :userId", userId);
        delete("DELETE FROM team_memberships WHERE user_id = :userId", userId);
        delete("DELETE FROM organization_memberships WHERE user_id = :userId", userId);
        delete("DELETE FROM trainer_feedbacks WHERE player_id = :userId OR trainer_id = :userId", userId);
        delete("DELETE FROM trainer_follows WHERE player_id = :userId OR trainer_id = :userId", userId);
        delete("DELETE FROM user_friendships WHERE requester_id = :userId OR recipient_id = :userId OR user_high_id = :userId OR user_low_id = :userId", userId);
        delete("DELETE FROM user_blocks WHERE blocker_id = :userId OR blocked_id = :userId", userId);
        delete("DELETE FROM conversation_participants WHERE user_id = :userId", userId);
        delete("DELETE FROM event_participants WHERE user_id = :userId", userId);
        delete("DELETE FROM journal_entries WHERE player_id = :userId", userId);
        delete("DELETE FROM athlete_goals WHERE player_id = :userId", userId);
        delete("DELETE FROM athlete_badges WHERE player_id = :userId", userId);
        delete("DELETE FROM athlete_points WHERE player_id = :userId", userId);
        delete("DELETE FROM rankings WHERE player_id = :userId", userId);
        delete("DELETE FROM scout_saved_filters WHERE scout_id = :userId", userId);
        delete("DELETE FROM creator_certifications WHERE user_id = :userId AND COALESCE(cert_doc_url, '') = ''", userId);
        if (cvThumbUnmapped == 0) delete("DELETE FROM player_cv WHERE player_id = :userId", userId);
        delete("DELETE FROM scout_profiles WHERE user_id = :userId", userId);
        delete("DELETE FROM trainer_profiles WHERE user_id = :userId", userId);
        delete("DELETE FROM creator_profiles WHERE user_id = :userId", userId);
        delete("DELETE FROM athlete_sport_profiles WHERE athlete_user_id = :userId", userId);
        delete("DELETE FROM athlete_profiles ap WHERE ap.user_id = :userId " +
                "AND NOT EXISTS (SELECT 1 FROM guardian_relationships gr WHERE gr.athlete_user_id = ap.user_id)", userId);
        delete("DELETE FROM user_roles WHERE user_id = :userId", userId);
        delete("DELETE FROM notifications WHERE user_id = :userId", userId);
        delete("DELETE FROM device_tokens WHERE user_id = :userId", userId);
        delete("DELETE FROM email_action_tokens WHERE user_id = :userId", userId);
        delete("DELETE FROM auth_revoked_tokens WHERE user_id = :userId", userId);
        delete("DELETE FROM user_activity_logs WHERE user_id = :userId", userId);

        delete("DELETE FROM training_sessions WHERE player_id = :userId", userId);
        if (shotClips == 0) {
            // workout_sessions owns shot_events through ON DELETE CASCADE.
            delete("DELETE FROM workout_sessions WHERE player_id = :userId", userId);
            delete("DELETE FROM players WHERE id = :userId", userId);
        } else {
            // The schema does not record a bucket for these legacy clip paths.
            // Preserve their parent rows for manual Storage mapping, but scrub player PII.
            entityManager.createNativeQuery(
                    "UPDATE players SET birth_date = NULL, height_cm = NULL, weight_kg = NULL, level = NULL, " +
                    "dominant_hand = NULL, country = NULL, city = NULL, approximate_age = NULL, gender = NULL, " +
                    "wingspan_cm = NULL, vertical_jump_cm = NULL, preferred_position_id = NULL WHERE id = :userId")
                    .setParameter("userId", userId).executeUpdate();
            delete("DELETE FROM player_positions WHERE player_id = :userId", userId);
            delete("DELETE FROM game_matches WHERE player_id = :userId", userId);
        }

        entityManager.createNativeQuery("UPDATE exercises SET owner_id = NULL WHERE owner_id = :userId")
                .setParameter("userId", userId).executeUpdate();
        entityManager.createNativeQuery("UPDATE training_programs SET owner_id = NULL WHERE owner_id = :userId")
                .setParameter("userId", userId).executeUpdate();
        entityManager.createNativeQuery("UPDATE organizations SET created_by = NULL WHERE created_by = :userId")
                .setParameter("userId", userId).executeUpdate();
        entityManager.createNativeQuery("UPDATE event_locations SET created_by = NULL WHERE created_by = :userId")
                .setParameter("userId", userId).executeUpdate();
        entityManager.createNativeQuery(
                "UPDATE messages SET content = NULL, deleted_at = COALESCE(deleted_at, now()) " +
                "WHERE sender_id = :userId")
                .setParameter("userId", userId).executeUpdate();
        entityManager.createNativeQuery("UPDATE users SET verified_by = NULL WHERE verified_by = :userId")
                .setParameter("userId", userId).executeUpdate();

        entityManager.createNativeQuery(
                "UPDATE users SET username = 'deleted_' || replace(id::text, '-', ''), " +
                "email = 'deleted+' || id::text || '@invalid.mvpiq', password_hash = NULL, " +
                "display_name = 'Deleted account', verified = FALSE, verified_by = NULL, " +
                "verified_at = NULL, public_profile = FALSE, bio = NULL, " +
                "avatar_url = CASE WHEN COALESCE(avatar_url, '') = '' THEN NULL ELSE avatar_url END, " +
                "deleted_at = COALESCE(deleted_at, now()), " +
                "status = 'SUSPENDED', updated_at = now() WHERE id = :userId")
                .setParameter("userId", userId).executeUpdate();

        long sharedRecords = count(
                "SELECT " +
                "(SELECT COUNT(*) FROM guardian_relationships WHERE athlete_user_id = :userId OR guardian_user_id = :userId) + " +
                "(SELECT COUNT(*) FROM events WHERE creator_id = :userId) + " +
                "(SELECT COUNT(*) FROM official_feed_items WHERE author_id = :userId) + " +
                "(SELECT COUNT(*) FROM team_matches WHERE created_by = :userId) + " +
                "(SELECT COUNT(*) FROM team_match_reports WHERE created_by = :userId OR submitted_by = :userId OR confirmed_by = :userId) + " +
                "(SELECT COUNT(*) FROM team_match_callups WHERE created_by = :userId OR published_by = :userId) + " +
                "(SELECT COUNT(*) FROM team_match_callup_audits WHERE actor_id = :userId) + " +
                "(SELECT COUNT(*) FROM team_match_report_events WHERE actor_id = :userId) + " +
                "(SELECT COUNT(*) FROM creator_revenue_share WHERE creator_id = :userId)", userId) + messagesToReview + organizationsToReview;

        String reviewReason = null;
        if (unsupportedMedia > 0) reviewReason = "UNSUPPORTED_MEDIA_OR_DERIVATIVE";
        else if (avatarToReview > 0) reviewReason = "UNMAPPED_AVATAR_STORAGE";
        else if (creatorCertDocs > 0 || certUnmapped > 0) reviewReason = "UNMAPPED_CERTIFICATION_DOCUMENT";
        else if (cvThumbsToReview > 0 || cvThumbUnmapped > 0) reviewReason = "UNMAPPED_CV_HIGHLIGHT_THUMBNAIL";
        else if (avatarToReview > 0 || avatarUnmapped > 0) reviewReason = "UNMAPPED_AVATAR_STORAGE";
        else if (shotClips > 0) reviewReason = "UNMAPPED_SHOT_CLIP_BUCKET";
        else if (sharedRecords > 0) reviewReason = "SHARED_OR_LEGAL_RECORDS_RETAINED";

        entityManager.createNativeQuery(
                "UPDATE data_erasure_requests SET inventory_completed_at = now(), tombstoned_at = now(), " +
                "manual_review_required = (:reason IS NOT NULL), review_reason_code = :reason, " +
                "status = CASE WHEN :reason IS NULL THEN 'PROCESSING' ELSE 'REVIEW_REQUIRED' END, " +
                "updated_at = now() WHERE id = :id")
                .setParameter("reason", reviewReason)
                .setParameter("id", requestId)
                .executeUpdate();

        if (reviewReason == null) completeIfStorageFinished(requestId);
        LOG.infof("Account erasure inventory completed for request %s; status=%s",
                requestId, reviewReason == null ? "PROCESSING" : "REVIEW_REQUIRED");
    }

    @Transactional
    public void reconcile() {
        entityManager.createNativeQuery(
                "UPDATE data_erasure_requests r SET status = 'REVIEW_REQUIRED', " +
                "review_reason_code = 'LEGAL_HOLD_ACTIVE', updated_at = now() " +
                "WHERE r.status = 'PROCESSING' AND r.inventory_completed_at IS NOT NULL " +
                "AND (r.legal_hold = TRUE OR EXISTS (SELECT 1 FROM data_retention_holds h " +
                "WHERE h.user_id = r.user_id AND (h.expires_at IS NULL OR h.expires_at > now())))")
                .executeUpdate();

        entityManager.createNativeQuery(
                "UPDATE data_erasure_requests r SET " +
                "status = CASE WHEN r.inventory_completed_at IS NULL THEN 'RETRY' ELSE 'PROCESSING' END, " +
                "review_reason_code = NULL, started_at = NULL, next_attempt_at = now(), updated_at = now() " +
                "WHERE r.status = 'REVIEW_REQUIRED' AND r.review_reason_code = 'LEGAL_HOLD_ACTIVE' " +
                "AND r.legal_hold = FALSE AND NOT EXISTS (SELECT 1 FROM data_retention_holds h " +
                "WHERE h.user_id = r.user_id AND (h.expires_at IS NULL OR h.expires_at > now()))")
                .executeUpdate();

        entityManager.createNativeQuery(
                "UPDATE data_erasure_requests r SET status = 'REVIEW_REQUIRED', " +
                "review_reason_code = 'STORAGE_DELETION_DEAD_LETTER', updated_at = now() " +
                "WHERE r.status IN ('PROCESSING','REVIEW_REQUIRED') AND EXISTS (" +
                "SELECT 1 FROM storage_deletion_outbox o WHERE o.erasure_request_id = r.id AND o.status = 'DEAD_LETTER')")
                .executeUpdate();

        entityManager.createNativeQuery(
                "UPDATE data_erasure_requests r SET " +
                "status = CASE WHEN r.manual_review_required THEN 'REVIEW_REQUIRED' ELSE 'COMPLETED' END, " +
                "completed_at = CASE WHEN r.manual_review_required THEN r.completed_at ELSE now() END, " +
                "review_reason_code = CASE WHEN r.manual_review_required AND r.review_reason_code IS NULL " +
                "THEN 'SHARED_OR_UNMAPPED_DATA_REQUIRES_REVIEW' ELSE r.review_reason_code END, updated_at = now() " +
                "WHERE r.status = 'PROCESSING' AND r.inventory_completed_at IS NOT NULL " +
                "AND NOT EXISTS (SELECT 1 FROM storage_deletion_outbox o WHERE o.erasure_request_id = r.id " +
                "AND o.status IN ('PENDING','PROCESSING','RETRY','DEAD_LETTER'))")
                .executeUpdate();
    }

    private void completeIfStorageFinished(UUID requestId) {
        entityManager.createNativeQuery(
                "UPDATE data_erasure_requests r SET " +
                "status = CASE WHEN r.manual_review_required THEN 'REVIEW_REQUIRED' ELSE 'COMPLETED' END, " +
                "completed_at = CASE WHEN r.manual_review_required THEN r.completed_at ELSE now() END, " +
                "review_reason_code = CASE WHEN r.manual_review_required AND r.review_reason_code IS NULL " +
                "THEN 'SHARED_OR_UNMAPPED_DATA_REQUIRES_REVIEW' ELSE r.review_reason_code END, updated_at = now() " +
                "WHERE r.id = :id AND NOT EXISTS (SELECT 1 FROM storage_deletion_outbox o WHERE o.erasure_request_id = r.id " +
                "AND o.status IN ('PENDING','PROCESSING','RETRY','DEAD_LETTER'))")
                .setParameter("id", requestId).executeUpdate();
    }

    private int enqueueUrlAssets(UUID ownerId, UUID requestId, String selectSql,
                                 String table, String column, String keyType, String sourceType) {
        List<?> rows = entityManager.createNativeQuery(selectSql)
                .setParameter("userId", ownerId).getResultList();
        int unmapped = 0;
        for (Object raw : rows) {
            Object[] row = (Object[]) raw;
            UUID assetId = (UUID) row[0];
            String url = (String) row[1];
            Optional<StorageObjectLocation> location = storageService.parseStorageObjectLocation(url);
            if (location.isPresent()) {
                StorageObjectLocation object = location.get();
                deletionOutbox.enqueueErasureObjectDeletion(requestId, ownerId,
                        "ERASURE:" + requestId + ":" + keyType + ":" + assetId,
                        sourceType, assetId, object.bucket(), object.objectPath());
                entityManager.createNativeQuery("UPDATE " + table + " SET " + column + " = NULL WHERE id = :id")
                        .setParameter("id", assetId).executeUpdate();
            } else if (url.matches("(?i)^https?://.*")
                    && !url.toLowerCase().contains("/storage/v1/object/")) {
                entityManager.createNativeQuery("UPDATE " + table + " SET " + column + " = NULL WHERE id = :id")
                        .setParameter("id", assetId).executeUpdate();
            } else {
                unmapped++;
            }
        }
        return unmapped;
    }

    private void delete(String sql, UUID userId) {
        entityManager.createNativeQuery(sql).setParameter("userId", userId).executeUpdate();
    }

    private long count(String sql, UUID userId) {
        return ((Number) entityManager.createNativeQuery(sql)
                .setParameter("userId", userId).getSingleResult()).longValue();
    }
}
 " +
                "AND m.thumbnail_url IS NULL " +
                "ON CONFLICT (idempotency_key) DO NOTHING")
                .setParameter("requestId", requestId)
                .setParameter("userId", userId)
                .executeUpdate();

        long unsupportedMedia = count(
                "SELECT COUNT(*) FROM media_assets WHERE owner_id = :userId AND (" +
                "(storage_path IS NOT NULL AND (upper(COALESCE(storage_provider, '')) <> 'SUPABASE' OR storage_path ~* '^https?://')) " +
                "OR (upper(COALESCE(storage_provider, '')) = 'SUPABASE' AND storage_path IS NULL AND COALESCE(storage_url, '') <> '') " +
                "OR (upper(COALESCE(storage_provider, '')) <> 'SUPABASE' AND COALESCE(storage_url, '') <> '') " +
                "OR thumbnail_url IS NOT NULL)", userId);
        long avatarToReview = count("SELECT COUNT(*) FROM users WHERE id = :userId AND COALESCE(avatar_url, '') <> ''", userId);
        long creatorCertDocs = count("SELECT COUNT(*) FROM creator_certifications WHERE user_id = :userId AND COALESCE(cert_doc_url, '') <> ''", userId);
        long cvThumbsToReview = count(
                "SELECT COUNT(*) FROM player_cv_highlights h JOIN player_cv cv ON cv.id = h.cv_id " +
                "WHERE cv.player_id = :userId AND COALESCE(h.thumbnail_url, '') <> ''", userId);
        long shotClips = count(
                "SELECT COUNT(*) FROM shot_events se JOIN workout_sessions ws ON ws.id = se.workout_session_id " +
                "WHERE ws.player_id = :userId AND se.video_clip_path IS NOT NULL", userId);
        long messagesToReview = count("SELECT COUNT(*) FROM messages WHERE sender_id = :userId", userId);
        long organizationsToReview = count("SELECT COUNT(*) FROM organizations WHERE created_by = :userId", userId);

        // Only clear a Storage path after its exact object coordinates have been
        // durably enqueued. Unknown providers, URL-shaped paths and thumbnails
        // remain visible to the manual-review queue instead of being orphaned.
        entityManager.createNativeQuery(
                "UPDATE media_assets SET owner_id = NULL, title = 'Removed media', description = NULL, " +
                "visibility = 'PRIVATE', storage_url = '', storage_path = NULL, external_url = NULL " +
                "WHERE owner_id = :userId AND upper(COALESCE(storage_provider, '')) = 'SUPABASE' " +
                "AND storage_path IS NOT NULL AND storage_path !~* '^https?://' AND thumbnail_url IS NULL")
                .setParameter("userId", userId).executeUpdate();
        entityManager.createNativeQuery(
                "UPDATE media_assets SET owner_id = NULL, title = 'Removed media', description = NULL, " +
                "visibility = 'PRIVATE', external_url = NULL " +
                "WHERE owner_id = :userId AND storage_path IS NULL AND COALESCE(storage_url, '') = '' " +
                "AND thumbnail_url IS NULL")
                .setParameter("userId", userId).executeUpdate();

        // Remove account-owned operational/profile data. Shared competition,
        // conversation, consent and audit records are deliberately preserved.
        delete("DELETE FROM trainer_athlete_assignments WHERE trainer_user_id = :userId", userId);
        delete("DELETE FROM training_program_assignments WHERE athlete_user_id = :userId OR trainer_user_id = :userId", userId);
        delete("DELETE FROM training_program_interest_requests WHERE athlete_user_id = :userId OR trainer_user_id = :userId", userId);
        delete("DELETE FROM team_memberships WHERE user_id = :userId", userId);
        delete("DELETE FROM organization_memberships WHERE user_id = :userId", userId);
        delete("DELETE FROM trainer_feedbacks WHERE player_id = :userId OR trainer_id = :userId", userId);
        delete("DELETE FROM trainer_follows WHERE player_id = :userId OR trainer_id = :userId", userId);
        delete("DELETE FROM user_friendships WHERE requester_id = :userId OR recipient_id = :userId OR user_high_id = :userId OR user_low_id = :userId", userId);
        delete("DELETE FROM user_blocks WHERE blocker_id = :userId OR blocked_id = :userId", userId);
        delete("DELETE FROM conversation_participants WHERE user_id = :userId", userId);
        delete("DELETE FROM event_participants WHERE user_id = :userId", userId);
        delete("DELETE FROM journal_entries WHERE player_id = :userId", userId);
        delete("DELETE FROM athlete_goals WHERE player_id = :userId", userId);
        delete("DELETE FROM athlete_badges WHERE player_id = :userId", userId);
        delete("DELETE FROM athlete_points WHERE player_id = :userId", userId);
        delete("DELETE FROM rankings WHERE player_id = :userId", userId);
        delete("DELETE FROM scout_saved_filters WHERE scout_id = :userId", userId);
        delete("DELETE FROM creator_certifications WHERE user_id = :userId AND COALESCE(cert_doc_url, '') = ''", userId);
        if (cvThumbUnmapped == 0) delete("DELETE FROM player_cv WHERE player_id = :userId", userId);
        delete("DELETE FROM scout_profiles WHERE user_id = :userId", userId);
        delete("DELETE FROM trainer_profiles WHERE user_id = :userId", userId);
        delete("DELETE FROM creator_profiles WHERE user_id = :userId", userId);
        delete("DELETE FROM athlete_sport_profiles WHERE athlete_user_id = :userId", userId);
        delete("DELETE FROM athlete_profiles ap WHERE ap.user_id = :userId " +
                "AND NOT EXISTS (SELECT 1 FROM guardian_relationships gr WHERE gr.athlete_user_id = ap.user_id)", userId);
        delete("DELETE FROM user_roles WHERE user_id = :userId", userId);
        delete("DELETE FROM notifications WHERE user_id = :userId", userId);
        delete("DELETE FROM device_tokens WHERE user_id = :userId", userId);
        delete("DELETE FROM email_action_tokens WHERE user_id = :userId", userId);
        delete("DELETE FROM auth_revoked_tokens WHERE user_id = :userId", userId);
        delete("DELETE FROM user_activity_logs WHERE user_id = :userId", userId);

        delete("DELETE FROM training_sessions WHERE player_id = :userId", userId);
        if (shotClips == 0) {
            // workout_sessions owns shot_events through ON DELETE CASCADE.
            delete("DELETE FROM workout_sessions WHERE player_id = :userId", userId);
            delete("DELETE FROM players WHERE id = :userId", userId);
        } else {
            // The schema does not record a bucket for these legacy clip paths.
            // Preserve their parent rows for manual Storage mapping, but scrub player PII.
            entityManager.createNativeQuery(
                    "UPDATE players SET birth_date = NULL, height_cm = NULL, weight_kg = NULL, level = NULL, " +
                    "dominant_hand = NULL, country = NULL, city = NULL, approximate_age = NULL, gender = NULL, " +
                    "wingspan_cm = NULL, vertical_jump_cm = NULL, preferred_position_id = NULL WHERE id = :userId")
                    .setParameter("userId", userId).executeUpdate();
            delete("DELETE FROM player_positions WHERE player_id = :userId", userId);
            delete("DELETE FROM game_matches WHERE player_id = :userId", userId);
        }

        entityManager.createNativeQuery("UPDATE exercises SET owner_id = NULL WHERE owner_id = :userId")
                .setParameter("userId", userId).executeUpdate();
        entityManager.createNativeQuery("UPDATE training_programs SET owner_id = NULL WHERE owner_id = :userId")
                .setParameter("userId", userId).executeUpdate();
        entityManager.createNativeQuery("UPDATE organizations SET created_by = NULL WHERE created_by = :userId")
                .setParameter("userId", userId).executeUpdate();
        entityManager.createNativeQuery("UPDATE event_locations SET created_by = NULL WHERE created_by = :userId")
                .setParameter("userId", userId).executeUpdate();
        entityManager.createNativeQuery(
                "UPDATE messages SET content = NULL, deleted_at = COALESCE(deleted_at, now()) " +
                "WHERE sender_id = :userId")
                .setParameter("userId", userId).executeUpdate();
        entityManager.createNativeQuery("UPDATE users SET verified_by = NULL WHERE verified_by = :userId")
                .setParameter("userId", userId).executeUpdate();

        entityManager.createNativeQuery(
                "UPDATE users SET username = 'deleted_' || replace(id::text, '-', ''), " +
                "email = 'deleted+' || id::text || '@invalid.mvpiq', password_hash = NULL, " +
                "display_name = 'Deleted account', verified = FALSE, verified_by = NULL, " +
                "verified_at = NULL, public_profile = FALSE, bio = NULL, " +
                "avatar_url = CASE WHEN COALESCE(avatar_url, '') = '' THEN NULL ELSE avatar_url END, " +
                "deleted_at = COALESCE(deleted_at, now()), " +
                "status = 'SUSPENDED', updated_at = now() WHERE id = :userId")
                .setParameter("userId", userId).executeUpdate();

        long sharedRecords = count(
                "SELECT " +
                "(SELECT COUNT(*) FROM guardian_relationships WHERE athlete_user_id = :userId OR guardian_user_id = :userId) + " +
                "(SELECT COUNT(*) FROM events WHERE creator_id = :userId) + " +
                "(SELECT COUNT(*) FROM official_feed_items WHERE author_id = :userId) + " +
                "(SELECT COUNT(*) FROM team_matches WHERE created_by = :userId) + " +
                "(SELECT COUNT(*) FROM team_match_reports WHERE created_by = :userId OR submitted_by = :userId OR confirmed_by = :userId) + " +
                "(SELECT COUNT(*) FROM team_match_callups WHERE created_by = :userId OR published_by = :userId) + " +
                "(SELECT COUNT(*) FROM team_match_callup_audits WHERE actor_id = :userId) + " +
                "(SELECT COUNT(*) FROM team_match_report_events WHERE actor_id = :userId) + " +
                "(SELECT COUNT(*) FROM creator_revenue_share WHERE creator_id = :userId)", userId) + messagesToReview + organizationsToReview;

        String reviewReason = null;
        if (unsupportedMedia > 0) reviewReason = "UNSUPPORTED_MEDIA_OR_DERIVATIVE";
        else if (avatarToReview > 0) reviewReason = "UNMAPPED_AVATAR_STORAGE";
        else if (creatorCertDocs > 0 || certUnmapped > 0) reviewReason = "UNMAPPED_CERTIFICATION_DOCUMENT";
        else if (cvThumbsToReview > 0 || cvThumbUnmapped > 0) reviewReason = "UNMAPPED_CV_HIGHLIGHT_THUMBNAIL";
        else if (avatarToReview > 0 || avatarUnmapped > 0) reviewReason = "UNMAPPED_AVATAR_STORAGE";
        else if (shotClips > 0) reviewReason = "UNMAPPED_SHOT_CLIP_BUCKET";
        else if (sharedRecords > 0) reviewReason = "SHARED_OR_LEGAL_RECORDS_RETAINED";

        entityManager.createNativeQuery(
                "UPDATE data_erasure_requests SET inventory_completed_at = now(), tombstoned_at = now(), " +
                "manual_review_required = (:reason IS NOT NULL), review_reason_code = :reason, " +
                "status = CASE WHEN :reason IS NULL THEN 'PROCESSING' ELSE 'REVIEW_REQUIRED' END, " +
                "updated_at = now() WHERE id = :id")
                .setParameter("reason", reviewReason)
                .setParameter("id", requestId)
                .executeUpdate();

        if (reviewReason == null) completeIfStorageFinished(requestId);
        LOG.infof("Account erasure inventory completed for request %s; status=%s",
                requestId, reviewReason == null ? "PROCESSING" : "REVIEW_REQUIRED");
    }

    @Transactional
    public void reconcile() {
        entityManager.createNativeQuery(
                "UPDATE data_erasure_requests r SET status = 'REVIEW_REQUIRED', " +
                "review_reason_code = 'LEGAL_HOLD_ACTIVE', updated_at = now() " +
                "WHERE r.status = 'PROCESSING' AND r.inventory_completed_at IS NOT NULL " +
                "AND (r.legal_hold = TRUE OR EXISTS (SELECT 1 FROM data_retention_holds h " +
                "WHERE h.user_id = r.user_id AND (h.expires_at IS NULL OR h.expires_at > now())))")
                .executeUpdate();

        entityManager.createNativeQuery(
                "UPDATE data_erasure_requests r SET " +
                "status = CASE WHEN r.inventory_completed_at IS NULL THEN 'RETRY' ELSE 'PROCESSING' END, " +
                "review_reason_code = NULL, started_at = NULL, next_attempt_at = now(), updated_at = now() " +
                "WHERE r.status = 'REVIEW_REQUIRED' AND r.review_reason_code = 'LEGAL_HOLD_ACTIVE' " +
                "AND r.legal_hold = FALSE AND NOT EXISTS (SELECT 1 FROM data_retention_holds h " +
                "WHERE h.user_id = r.user_id AND (h.expires_at IS NULL OR h.expires_at > now()))")
                .executeUpdate();

        entityManager.createNativeQuery(
                "UPDATE data_erasure_requests r SET status = 'REVIEW_REQUIRED', " +
                "review_reason_code = 'STORAGE_DELETION_DEAD_LETTER', updated_at = now() " +
                "WHERE r.status IN ('PROCESSING','REVIEW_REQUIRED') AND EXISTS (" +
                "SELECT 1 FROM storage_deletion_outbox o WHERE o.erasure_request_id = r.id AND o.status = 'DEAD_LETTER')")
                .executeUpdate();

        entityManager.createNativeQuery(
                "UPDATE data_erasure_requests r SET " +
                "status = CASE WHEN r.manual_review_required THEN 'REVIEW_REQUIRED' ELSE 'COMPLETED' END, " +
                "completed_at = CASE WHEN r.manual_review_required THEN r.completed_at ELSE now() END, " +
                "review_reason_code = CASE WHEN r.manual_review_required AND r.review_reason_code IS NULL " +
                "THEN 'SHARED_OR_UNMAPPED_DATA_REQUIRES_REVIEW' ELSE r.review_reason_code END, updated_at = now() " +
                "WHERE r.status = 'PROCESSING' AND r.inventory_completed_at IS NOT NULL " +
                "AND NOT EXISTS (SELECT 1 FROM storage_deletion_outbox o WHERE o.erasure_request_id = r.id " +
                "AND o.status IN ('PENDING','PROCESSING','RETRY','DEAD_LETTER'))")
                .executeUpdate();
    }

    private void completeIfStorageFinished(UUID requestId) {
        entityManager.createNativeQuery(
                "UPDATE data_erasure_requests r SET " +
                "status = CASE WHEN r.manual_review_required THEN 'REVIEW_REQUIRED' ELSE 'COMPLETED' END, " +
                "completed_at = CASE WHEN r.manual_review_required THEN r.completed_at ELSE now() END, " +
                "review_reason_code = CASE WHEN r.manual_review_required AND r.review_reason_code IS NULL " +
                "THEN 'SHARED_OR_UNMAPPED_DATA_REQUIRES_REVIEW' ELSE r.review_reason_code END, updated_at = now() " +
                "WHERE r.id = :id AND NOT EXISTS (SELECT 1 FROM storage_deletion_outbox o WHERE o.erasure_request_id = r.id " +
                "AND o.status IN ('PENDING','PROCESSING','RETRY','DEAD_LETTER'))")
                .setParameter("id", requestId).executeUpdate();
    }

    private int enqueueUrlAssets(UUID ownerId, UUID requestId, String selectSql,
                                 String table, String column, String keyType, String sourceType) {
        List<?> rows = entityManager.createNativeQuery(selectSql)
                .setParameter("userId", ownerId).getResultList();
        int unmapped = 0;
        for (Object raw : rows) {
            Object[] row = (Object[]) raw;
            UUID assetId = (UUID) row[0];
            String url = (String) row[1];
            Optional<StorageObjectLocation> location = storageService.parseStorageObjectLocation(url);
            if (location.isPresent()) {
                StorageObjectLocation object = location.get();
                deletionOutbox.enqueueErasureObjectDeletion(requestId, ownerId,
                        "ERASURE:" + requestId + ":" + keyType + ":" + assetId,
                        sourceType, assetId, object.bucket(), object.objectPath());
                entityManager.createNativeQuery("UPDATE " + table + " SET " + column + " = NULL WHERE id = :id")
                        .setParameter("id", assetId).executeUpdate();
            } else if (url.matches("(?i)^https?://.*")
                    && !url.toLowerCase().contains("/storage/v1/object/")) {
                entityManager.createNativeQuery("UPDATE " + table + " SET " + column + " = NULL WHERE id = :id")
                        .setParameter("id", assetId).executeUpdate();
            } else {
                unmapped++;
            }
        }
        return unmapped;
    }

    private void delete(String sql, UUID userId) {
        entityManager.createNativeQuery(sql).setParameter("userId", userId).executeUpdate();
    }

    private long count(String sql, UUID userId) {
        return ((Number) entityManager.createNativeQuery(sql)
                .setParameter("userId", userId).getSingleResult()).longValue();
    }
}
))) " +
                "OR (upper(COALESCE(storage_provider, '')) = 'SUPABASE' AND storage_path IS NULL AND COALESCE(storage_url, '') <> '') " +
                "OR (upper(COALESCE(storage_provider, '')) <> 'SUPABASE' AND COALESCE(storage_url, '') <> '') " +
                "OR thumbnail_url IS NOT NULL)", userId);
        long avatarToReview = count("SELECT COUNT(*) FROM users WHERE id = :userId AND COALESCE(avatar_url, '') <> ''", userId);
        long creatorCertDocs = count("SELECT COUNT(*) FROM creator_certifications WHERE user_id = :userId AND COALESCE(cert_doc_url, '') <> ''", userId);
        long cvThumbsToReview = count(
                "SELECT COUNT(*) FROM player_cv_highlights h JOIN player_cv cv ON cv.id = h.cv_id " +
                "WHERE cv.player_id = :userId AND COALESCE(h.thumbnail_url, '') <> ''", userId);
        long shotClips = count(
                "SELECT COUNT(*) FROM shot_events se JOIN workout_sessions ws ON ws.id = se.workout_session_id " +
                "WHERE ws.player_id = :userId AND se.video_clip_path IS NOT NULL", userId);
        long messagesToReview = count("SELECT COUNT(*) FROM messages WHERE sender_id = :userId", userId);
        long organizationsToReview = count("SELECT COUNT(*) FROM organizations WHERE created_by = :userId", userId);

        // Only clear a Storage path after its exact object coordinates have been
        // durably enqueued. Unknown providers, URL-shaped paths and thumbnails
        // remain visible to the manual-review queue instead of being orphaned.
        entityManager.createNativeQuery(
                "UPDATE media_assets SET owner_id = NULL, title = 'Removed media', description = NULL, " +
                "visibility = 'PRIVATE', storage_url = '', storage_path = NULL, external_url = NULL " +
                "WHERE owner_id = :userId AND upper(COALESCE(storage_provider, '')) = 'SUPABASE' " +
                "AND storage_path IS NOT NULL AND storage_path !~* '^https?://' AND thumbnail_url IS NULL")
                .setParameter("userId", userId).executeUpdate();
        entityManager.createNativeQuery(
                "UPDATE media_assets SET owner_id = NULL, title = 'Removed media', description = NULL, " +
                "visibility = 'PRIVATE', external_url = NULL " +
                "WHERE owner_id = :userId AND storage_path IS NULL AND COALESCE(storage_url, '') = '' " +
                "AND thumbnail_url IS NULL")
                .setParameter("userId", userId).executeUpdate();

        // Remove account-owned operational/profile data. Shared competition,
        // conversation, consent and audit records are deliberately preserved.
        delete("DELETE FROM trainer_athlete_assignments WHERE trainer_user_id = :userId", userId);
        delete("DELETE FROM training_program_assignments WHERE athlete_user_id = :userId OR trainer_user_id = :userId", userId);
        delete("DELETE FROM training_program_interest_requests WHERE athlete_user_id = :userId OR trainer_user_id = :userId", userId);
        delete("DELETE FROM team_memberships WHERE user_id = :userId", userId);
        delete("DELETE FROM organization_memberships WHERE user_id = :userId", userId);
        delete("DELETE FROM trainer_feedbacks WHERE player_id = :userId OR trainer_id = :userId", userId);
        delete("DELETE FROM trainer_follows WHERE player_id = :userId OR trainer_id = :userId", userId);
        delete("DELETE FROM user_friendships WHERE requester_id = :userId OR recipient_id = :userId OR user_high_id = :userId OR user_low_id = :userId", userId);
        delete("DELETE FROM user_blocks WHERE blocker_id = :userId OR blocked_id = :userId", userId);
        delete("DELETE FROM conversation_participants WHERE user_id = :userId", userId);
        delete("DELETE FROM event_participants WHERE user_id = :userId", userId);
        delete("DELETE FROM journal_entries WHERE player_id = :userId", userId);
        delete("DELETE FROM athlete_goals WHERE player_id = :userId", userId);
        delete("DELETE FROM athlete_badges WHERE player_id = :userId", userId);
        delete("DELETE FROM athlete_points WHERE player_id = :userId", userId);
        delete("DELETE FROM rankings WHERE player_id = :userId", userId);
        delete("DELETE FROM scout_saved_filters WHERE scout_id = :userId", userId);
        delete("DELETE FROM creator_certifications WHERE user_id = :userId AND COALESCE(cert_doc_url, '') = ''", userId);
        if (cvThumbUnmapped == 0) delete("DELETE FROM player_cv WHERE player_id = :userId", userId);
        delete("DELETE FROM scout_profiles WHERE user_id = :userId", userId);
        delete("DELETE FROM trainer_profiles WHERE user_id = :userId", userId);
        delete("DELETE FROM creator_profiles WHERE user_id = :userId", userId);
        delete("DELETE FROM athlete_sport_profiles WHERE athlete_user_id = :userId", userId);
        delete("DELETE FROM athlete_profiles ap WHERE ap.user_id = :userId " +
                "AND NOT EXISTS (SELECT 1 FROM guardian_relationships gr WHERE gr.athlete_user_id = ap.user_id)", userId);
        delete("DELETE FROM user_roles WHERE user_id = :userId", userId);
        delete("DELETE FROM notifications WHERE user_id = :userId", userId);
        delete("DELETE FROM device_tokens WHERE user_id = :userId", userId);
        delete("DELETE FROM email_action_tokens WHERE user_id = :userId", userId);
        delete("DELETE FROM auth_revoked_tokens WHERE user_id = :userId", userId);
        delete("DELETE FROM user_activity_logs WHERE user_id = :userId", userId);

        delete("DELETE FROM training_sessions WHERE player_id = :userId", userId);
        if (shotClips == 0) {
            // workout_sessions owns shot_events through ON DELETE CASCADE.
            delete("DELETE FROM workout_sessions WHERE player_id = :userId", userId);
            delete("DELETE FROM players WHERE id = :userId", userId);
        } else {
            // The schema does not record a bucket for these legacy clip paths.
            // Preserve their parent rows for manual Storage mapping, but scrub player PII.
            entityManager.createNativeQuery(
                    "UPDATE players SET birth_date = NULL, height_cm = NULL, weight_kg = NULL, level = NULL, " +
                    "dominant_hand = NULL, country = NULL, city = NULL, approximate_age = NULL, gender = NULL, " +
                    "wingspan_cm = NULL, vertical_jump_cm = NULL, preferred_position_id = NULL WHERE id = :userId")
                    .setParameter("userId", userId).executeUpdate();
            delete("DELETE FROM player_positions WHERE player_id = :userId", userId);
            delete("DELETE FROM game_matches WHERE player_id = :userId", userId);
        }

        entityManager.createNativeQuery("UPDATE exercises SET owner_id = NULL WHERE owner_id = :userId")
                .setParameter("userId", userId).executeUpdate();
        entityManager.createNativeQuery("UPDATE training_programs SET owner_id = NULL WHERE owner_id = :userId")
                .setParameter("userId", userId).executeUpdate();
        entityManager.createNativeQuery("UPDATE organizations SET created_by = NULL WHERE created_by = :userId")
                .setParameter("userId", userId).executeUpdate();
        entityManager.createNativeQuery("UPDATE event_locations SET created_by = NULL WHERE created_by = :userId")
                .setParameter("userId", userId).executeUpdate();
        entityManager.createNativeQuery(
                "UPDATE messages SET content = NULL, deleted_at = COALESCE(deleted_at, now()) " +
                "WHERE sender_id = :userId")
                .setParameter("userId", userId).executeUpdate();
        entityManager.createNativeQuery("UPDATE users SET verified_by = NULL WHERE verified_by = :userId")
                .setParameter("userId", userId).executeUpdate();

        entityManager.createNativeQuery(
                "UPDATE users SET username = 'deleted_' || replace(id::text, '-', ''), " +
                "email = 'deleted+' || id::text || '@invalid.mvpiq', password_hash = NULL, " +
                "display_name = 'Deleted account', verified = FALSE, verified_by = NULL, " +
                "verified_at = NULL, public_profile = FALSE, bio = NULL, " +
                "avatar_url = CASE WHEN COALESCE(avatar_url, '') = '' THEN NULL ELSE avatar_url END, " +
                "deleted_at = COALESCE(deleted_at, now()), " +
                "status = 'SUSPENDED', updated_at = now() WHERE id = :userId")
                .setParameter("userId", userId).executeUpdate();

        long sharedRecords = count(
                "SELECT " +
                "(SELECT COUNT(*) FROM guardian_relationships WHERE athlete_user_id = :userId OR guardian_user_id = :userId) + " +
                "(SELECT COUNT(*) FROM events WHERE creator_id = :userId) + " +
                "(SELECT COUNT(*) FROM official_feed_items WHERE author_id = :userId) + " +
                "(SELECT COUNT(*) FROM team_matches WHERE created_by = :userId) + " +
                "(SELECT COUNT(*) FROM team_match_reports WHERE created_by = :userId OR submitted_by = :userId OR confirmed_by = :userId) + " +
                "(SELECT COUNT(*) FROM team_match_callups WHERE created_by = :userId OR published_by = :userId) + " +
                "(SELECT COUNT(*) FROM team_match_callup_audits WHERE actor_id = :userId) + " +
                "(SELECT COUNT(*) FROM team_match_report_events WHERE actor_id = :userId) + " +
                "(SELECT COUNT(*) FROM creator_revenue_share WHERE creator_id = :userId)", userId) + messagesToReview + organizationsToReview;

        String reviewReason = null;
        if (unsupportedMedia > 0) reviewReason = "UNSUPPORTED_MEDIA_OR_DERIVATIVE";
        else if (avatarToReview > 0) reviewReason = "UNMAPPED_AVATAR_STORAGE";
        else if (creatorCertDocs > 0 || certUnmapped > 0) reviewReason = "UNMAPPED_CERTIFICATION_DOCUMENT";
        else if (cvThumbsToReview > 0 || cvThumbUnmapped > 0) reviewReason = "UNMAPPED_CV_HIGHLIGHT_THUMBNAIL";
        else if (avatarToReview > 0 || avatarUnmapped > 0) reviewReason = "UNMAPPED_AVATAR_STORAGE";
        else if (shotClips > 0) reviewReason = "UNMAPPED_SHOT_CLIP_BUCKET";
        else if (sharedRecords > 0) reviewReason = "SHARED_OR_LEGAL_RECORDS_RETAINED";

        entityManager.createNativeQuery(
                "UPDATE data_erasure_requests SET inventory_completed_at = now(), tombstoned_at = now(), " +
                "manual_review_required = (:reason IS NOT NULL), review_reason_code = :reason, " +
                "status = CASE WHEN :reason IS NULL THEN 'PROCESSING' ELSE 'REVIEW_REQUIRED' END, " +
                "updated_at = now() WHERE id = :id")
                .setParameter("reason", reviewReason)
                .setParameter("id", requestId)
                .executeUpdate();

        if (reviewReason == null) completeIfStorageFinished(requestId);
        LOG.infof("Account erasure inventory completed for request %s; status=%s",
                requestId, reviewReason == null ? "PROCESSING" : "REVIEW_REQUIRED");
    }

    @Transactional
    public void reconcile() {
        entityManager.createNativeQuery(
                "UPDATE data_erasure_requests r SET status = 'REVIEW_REQUIRED', " +
                "review_reason_code = 'LEGAL_HOLD_ACTIVE', updated_at = now() " +
                "WHERE r.status = 'PROCESSING' AND r.inventory_completed_at IS NOT NULL " +
                "AND (r.legal_hold = TRUE OR EXISTS (SELECT 1 FROM data_retention_holds h " +
                "WHERE h.user_id = r.user_id AND (h.expires_at IS NULL OR h.expires_at > now())))")
                .executeUpdate();

        entityManager.createNativeQuery(
                "UPDATE data_erasure_requests r SET " +
                "status = CASE WHEN r.inventory_completed_at IS NULL THEN 'RETRY' ELSE 'PROCESSING' END, " +
                "review_reason_code = NULL, started_at = NULL, next_attempt_at = now(), updated_at = now() " +
                "WHERE r.status = 'REVIEW_REQUIRED' AND r.review_reason_code = 'LEGAL_HOLD_ACTIVE' " +
                "AND r.legal_hold = FALSE AND NOT EXISTS (SELECT 1 FROM data_retention_holds h " +
                "WHERE h.user_id = r.user_id AND (h.expires_at IS NULL OR h.expires_at > now()))")
                .executeUpdate();

        entityManager.createNativeQuery(
                "UPDATE data_erasure_requests r SET status = 'REVIEW_REQUIRED', " +
                "review_reason_code = 'STORAGE_DELETION_DEAD_LETTER', updated_at = now() " +
                "WHERE r.status IN ('PROCESSING','REVIEW_REQUIRED') AND EXISTS (" +
                "SELECT 1 FROM storage_deletion_outbox o WHERE o.erasure_request_id = r.id AND o.status = 'DEAD_LETTER')")
                .executeUpdate();

        entityManager.createNativeQuery(
                "UPDATE data_erasure_requests r SET " +
                "status = CASE WHEN r.manual_review_required THEN 'REVIEW_REQUIRED' ELSE 'COMPLETED' END, " +
                "completed_at = CASE WHEN r.manual_review_required THEN r.completed_at ELSE now() END, " +
                "review_reason_code = CASE WHEN r.manual_review_required AND r.review_reason_code IS NULL " +
                "THEN 'SHARED_OR_UNMAPPED_DATA_REQUIRES_REVIEW' ELSE r.review_reason_code END, updated_at = now() " +
                "WHERE r.status = 'PROCESSING' AND r.inventory_completed_at IS NOT NULL " +
                "AND NOT EXISTS (SELECT 1 FROM storage_deletion_outbox o WHERE o.erasure_request_id = r.id " +
                "AND o.status IN ('PENDING','PROCESSING','RETRY','DEAD_LETTER'))")
                .executeUpdate();
    }

    private void completeIfStorageFinished(UUID requestId) {
        entityManager.createNativeQuery(
                "UPDATE data_erasure_requests r SET " +
                "status = CASE WHEN r.manual_review_required THEN 'REVIEW_REQUIRED' ELSE 'COMPLETED' END, " +
                "completed_at = CASE WHEN r.manual_review_required THEN r.completed_at ELSE now() END, " +
                "review_reason_code = CASE WHEN r.manual_review_required AND r.review_reason_code IS NULL " +
                "THEN 'SHARED_OR_UNMAPPED_DATA_REQUIRES_REVIEW' ELSE r.review_reason_code END, updated_at = now() " +
                "WHERE r.id = :id AND NOT EXISTS (SELECT 1 FROM storage_deletion_outbox o WHERE o.erasure_request_id = r.id " +
                "AND o.status IN ('PENDING','PROCESSING','RETRY','DEAD_LETTER'))")
                .setParameter("id", requestId).executeUpdate();
    }

    private int enqueueUrlAssets(UUID ownerId, UUID requestId, String selectSql,
                                 String table, String column, String keyType, String sourceType) {
        List<?> rows = entityManager.createNativeQuery(selectSql)
                .setParameter("userId", ownerId).getResultList();
        int unmapped = 0;
        for (Object raw : rows) {
            Object[] row = (Object[]) raw;
            UUID assetId = (UUID) row[0];
            String url = (String) row[1];
            Optional<StorageObjectLocation> location = storageService.parseStorageObjectLocation(url);
            if (location.isPresent()) {
                StorageObjectLocation object = location.get();
                deletionOutbox.enqueueErasureObjectDeletion(requestId, ownerId,
                        "ERASURE:" + requestId + ":" + keyType + ":" + assetId,
                        sourceType, assetId, object.bucket(), object.objectPath());
                entityManager.createNativeQuery("UPDATE " + table + " SET " + column + " = NULL WHERE id = :id")
                        .setParameter("id", assetId).executeUpdate();
            } else if (url.matches("(?i)^https?://.*")
                    && !url.toLowerCase().contains("/storage/v1/object/")) {
                entityManager.createNativeQuery("UPDATE " + table + " SET " + column + " = NULL WHERE id = :id")
                        .setParameter("id", assetId).executeUpdate();
            } else {
                unmapped++;
            }
        }
        return unmapped;
    }

    private void delete(String sql, UUID userId) {
        entityManager.createNativeQuery(sql).setParameter("userId", userId).executeUpdate();
    }

    private long count(String sql, UUID userId) {
        return ((Number) entityManager.createNativeQuery(sql)
                .setParameter("userId", userId).getSingleResult()).longValue();
    }
}
 " +
                "AND m.thumbnail_url IS NULL " +
                "ON CONFLICT (idempotency_key) DO NOTHING")
                .setParameter("requestId", requestId)
                .setParameter("userId", userId)
                .executeUpdate();

        long unsupportedMedia = count(
                "SELECT COUNT(*) FROM media_assets WHERE owner_id = :userId AND (" +
                "(storage_path IS NOT NULL AND (upper(COALESCE(storage_provider, '')) <> 'SUPABASE' OR storage_path ~* '^https?://')) " +
                "OR (upper(COALESCE(storage_provider, '')) = 'SUPABASE' AND storage_path IS NULL AND COALESCE(storage_url, '') <> '') " +
                "OR (upper(COALESCE(storage_provider, '')) <> 'SUPABASE' AND COALESCE(storage_url, '') <> '') " +
                "OR thumbnail_url IS NOT NULL)", userId);
        long avatarToReview = count("SELECT COUNT(*) FROM users WHERE id = :userId AND COALESCE(avatar_url, '') <> ''", userId);
        long creatorCertDocs = count("SELECT COUNT(*) FROM creator_certifications WHERE user_id = :userId AND COALESCE(cert_doc_url, '') <> ''", userId);
        long cvThumbsToReview = count(
                "SELECT COUNT(*) FROM player_cv_highlights h JOIN player_cv cv ON cv.id = h.cv_id " +
                "WHERE cv.player_id = :userId AND COALESCE(h.thumbnail_url, '') <> ''", userId);
        long shotClips = count(
                "SELECT COUNT(*) FROM shot_events se JOIN workout_sessions ws ON ws.id = se.workout_session_id " +
                "WHERE ws.player_id = :userId AND se.video_clip_path IS NOT NULL", userId);
        long messagesToReview = count("SELECT COUNT(*) FROM messages WHERE sender_id = :userId", userId);
        long organizationsToReview = count("SELECT COUNT(*) FROM organizations WHERE created_by = :userId", userId);

        // Only clear a Storage path after its exact object coordinates have been
        // durably enqueued. Unknown providers, URL-shaped paths and thumbnails
        // remain visible to the manual-review queue instead of being orphaned.
        entityManager.createNativeQuery(
                "UPDATE media_assets SET owner_id = NULL, title = 'Removed media', description = NULL, " +
                "visibility = 'PRIVATE', storage_url = '', storage_path = NULL, external_url = NULL " +
                "WHERE owner_id = :userId AND upper(COALESCE(storage_provider, '')) = 'SUPABASE' " +
                "AND storage_path IS NOT NULL AND storage_path !~* '^https?://' AND thumbnail_url IS NULL")
                .setParameter("userId", userId).executeUpdate();
        entityManager.createNativeQuery(
                "UPDATE media_assets SET owner_id = NULL, title = 'Removed media', description = NULL, " +
                "visibility = 'PRIVATE', external_url = NULL " +
                "WHERE owner_id = :userId AND storage_path IS NULL AND COALESCE(storage_url, '') = '' " +
                "AND thumbnail_url IS NULL")
                .setParameter("userId", userId).executeUpdate();

        // Remove account-owned operational/profile data. Shared competition,
        // conversation, consent and audit records are deliberately preserved.
        delete("DELETE FROM trainer_athlete_assignments WHERE trainer_user_id = :userId", userId);
        delete("DELETE FROM training_program_assignments WHERE athlete_user_id = :userId OR trainer_user_id = :userId", userId);
        delete("DELETE FROM training_program_interest_requests WHERE athlete_user_id = :userId OR trainer_user_id = :userId", userId);
        delete("DELETE FROM team_memberships WHERE user_id = :userId", userId);
        delete("DELETE FROM organization_memberships WHERE user_id = :userId", userId);
        delete("DELETE FROM trainer_feedbacks WHERE player_id = :userId OR trainer_id = :userId", userId);
        delete("DELETE FROM trainer_follows WHERE player_id = :userId OR trainer_id = :userId", userId);
        delete("DELETE FROM user_friendships WHERE requester_id = :userId OR recipient_id = :userId OR user_high_id = :userId OR user_low_id = :userId", userId);
        delete("DELETE FROM user_blocks WHERE blocker_id = :userId OR blocked_id = :userId", userId);
        delete("DELETE FROM conversation_participants WHERE user_id = :userId", userId);
        delete("DELETE FROM event_participants WHERE user_id = :userId", userId);
        delete("DELETE FROM journal_entries WHERE player_id = :userId", userId);
        delete("DELETE FROM athlete_goals WHERE player_id = :userId", userId);
        delete("DELETE FROM athlete_badges WHERE player_id = :userId", userId);
        delete("DELETE FROM athlete_points WHERE player_id = :userId", userId);
        delete("DELETE FROM rankings WHERE player_id = :userId", userId);
        delete("DELETE FROM scout_saved_filters WHERE scout_id = :userId", userId);
        delete("DELETE FROM creator_certifications WHERE user_id = :userId AND COALESCE(cert_doc_url, '') = ''", userId);
        if (cvThumbUnmapped == 0) delete("DELETE FROM player_cv WHERE player_id = :userId", userId);
        delete("DELETE FROM scout_profiles WHERE user_id = :userId", userId);
        delete("DELETE FROM trainer_profiles WHERE user_id = :userId", userId);
        delete("DELETE FROM creator_profiles WHERE user_id = :userId", userId);
        delete("DELETE FROM athlete_sport_profiles WHERE athlete_user_id = :userId", userId);
        delete("DELETE FROM athlete_profiles ap WHERE ap.user_id = :userId " +
                "AND NOT EXISTS (SELECT 1 FROM guardian_relationships gr WHERE gr.athlete_user_id = ap.user_id)", userId);
        delete("DELETE FROM user_roles WHERE user_id = :userId", userId);
        delete("DELETE FROM notifications WHERE user_id = :userId", userId);
        delete("DELETE FROM device_tokens WHERE user_id = :userId", userId);
        delete("DELETE FROM email_action_tokens WHERE user_id = :userId", userId);
        delete("DELETE FROM auth_revoked_tokens WHERE user_id = :userId", userId);
        delete("DELETE FROM user_activity_logs WHERE user_id = :userId", userId);

        delete("DELETE FROM training_sessions WHERE player_id = :userId", userId);
        if (shotClips == 0) {
            // workout_sessions owns shot_events through ON DELETE CASCADE.
            delete("DELETE FROM workout_sessions WHERE player_id = :userId", userId);
            delete("DELETE FROM players WHERE id = :userId", userId);
        } else {
            // The schema does not record a bucket for these legacy clip paths.
            // Preserve their parent rows for manual Storage mapping, but scrub player PII.
            entityManager.createNativeQuery(
                    "UPDATE players SET birth_date = NULL, height_cm = NULL, weight_kg = NULL, level = NULL, " +
                    "dominant_hand = NULL, country = NULL, city = NULL, approximate_age = NULL, gender = NULL, " +
                    "wingspan_cm = NULL, vertical_jump_cm = NULL, preferred_position_id = NULL WHERE id = :userId")
                    .setParameter("userId", userId).executeUpdate();
            delete("DELETE FROM player_positions WHERE player_id = :userId", userId);
            delete("DELETE FROM game_matches WHERE player_id = :userId", userId);
        }

        entityManager.createNativeQuery("UPDATE exercises SET owner_id = NULL WHERE owner_id = :userId")
                .setParameter("userId", userId).executeUpdate();
        entityManager.createNativeQuery("UPDATE training_programs SET owner_id = NULL WHERE owner_id = :userId")
                .setParameter("userId", userId).executeUpdate();
        entityManager.createNativeQuery("UPDATE organizations SET created_by = NULL WHERE created_by = :userId")
                .setParameter("userId", userId).executeUpdate();
        entityManager.createNativeQuery("UPDATE event_locations SET created_by = NULL WHERE created_by = :userId")
                .setParameter("userId", userId).executeUpdate();
        entityManager.createNativeQuery(
                "UPDATE messages SET content = NULL, deleted_at = COALESCE(deleted_at, now()) " +
                "WHERE sender_id = :userId")
                .setParameter("userId", userId).executeUpdate();
        entityManager.createNativeQuery("UPDATE users SET verified_by = NULL WHERE verified_by = :userId")
                .setParameter("userId", userId).executeUpdate();

        entityManager.createNativeQuery(
                "UPDATE users SET username = 'deleted_' || replace(id::text, '-', ''), " +
                "email = 'deleted+' || id::text || '@invalid.mvpiq', password_hash = NULL, " +
                "display_name = 'Deleted account', verified = FALSE, verified_by = NULL, " +
                "verified_at = NULL, public_profile = FALSE, bio = NULL, " +
                "avatar_url = CASE WHEN COALESCE(avatar_url, '') = '' THEN NULL ELSE avatar_url END, " +
                "deleted_at = COALESCE(deleted_at, now()), " +
                "status = 'SUSPENDED', updated_at = now() WHERE id = :userId")
                .setParameter("userId", userId).executeUpdate();

        long sharedRecords = count(
                "SELECT " +
                "(SELECT COUNT(*) FROM guardian_relationships WHERE athlete_user_id = :userId OR guardian_user_id = :userId) + " +
                "(SELECT COUNT(*) FROM events WHERE creator_id = :userId) + " +
                "(SELECT COUNT(*) FROM official_feed_items WHERE author_id = :userId) + " +
                "(SELECT COUNT(*) FROM team_matches WHERE created_by = :userId) + " +
                "(SELECT COUNT(*) FROM team_match_reports WHERE created_by = :userId OR submitted_by = :userId OR confirmed_by = :userId) + " +
                "(SELECT COUNT(*) FROM team_match_callups WHERE created_by = :userId OR published_by = :userId) + " +
                "(SELECT COUNT(*) FROM team_match_callup_audits WHERE actor_id = :userId) + " +
                "(SELECT COUNT(*) FROM team_match_report_events WHERE actor_id = :userId) + " +
                "(SELECT COUNT(*) FROM creator_revenue_share WHERE creator_id = :userId)", userId) + messagesToReview + organizationsToReview;

        String reviewReason = null;
        if (unsupportedMedia > 0) reviewReason = "UNSUPPORTED_MEDIA_OR_DERIVATIVE";
        else if (avatarToReview > 0) reviewReason = "UNMAPPED_AVATAR_STORAGE";
        else if (creatorCertDocs > 0 || certUnmapped > 0) reviewReason = "UNMAPPED_CERTIFICATION_DOCUMENT";
        else if (cvThumbsToReview > 0 || cvThumbUnmapped > 0) reviewReason = "UNMAPPED_CV_HIGHLIGHT_THUMBNAIL";
        else if (avatarToReview > 0 || avatarUnmapped > 0) reviewReason = "UNMAPPED_AVATAR_STORAGE";
        else if (shotClips > 0) reviewReason = "UNMAPPED_SHOT_CLIP_BUCKET";
        else if (sharedRecords > 0) reviewReason = "SHARED_OR_LEGAL_RECORDS_RETAINED";

        entityManager.createNativeQuery(
                "UPDATE data_erasure_requests SET inventory_completed_at = now(), tombstoned_at = now(), " +
                "manual_review_required = (:reason IS NOT NULL), review_reason_code = :reason, " +
                "status = CASE WHEN :reason IS NULL THEN 'PROCESSING' ELSE 'REVIEW_REQUIRED' END, " +
                "updated_at = now() WHERE id = :id")
                .setParameter("reason", reviewReason)
                .setParameter("id", requestId)
                .executeUpdate();

        if (reviewReason == null) completeIfStorageFinished(requestId);
        LOG.infof("Account erasure inventory completed for request %s; status=%s",
                requestId, reviewReason == null ? "PROCESSING" : "REVIEW_REQUIRED");
    }

    @Transactional
    public void reconcile() {
        entityManager.createNativeQuery(
                "UPDATE data_erasure_requests r SET status = 'REVIEW_REQUIRED', " +
                "review_reason_code = 'LEGAL_HOLD_ACTIVE', updated_at = now() " +
                "WHERE r.status = 'PROCESSING' AND r.inventory_completed_at IS NOT NULL " +
                "AND (r.legal_hold = TRUE OR EXISTS (SELECT 1 FROM data_retention_holds h " +
                "WHERE h.user_id = r.user_id AND (h.expires_at IS NULL OR h.expires_at > now())))")
                .executeUpdate();

        entityManager.createNativeQuery(
                "UPDATE data_erasure_requests r SET " +
                "status = CASE WHEN r.inventory_completed_at IS NULL THEN 'RETRY' ELSE 'PROCESSING' END, " +
                "review_reason_code = NULL, started_at = NULL, next_attempt_at = now(), updated_at = now() " +
                "WHERE r.status = 'REVIEW_REQUIRED' AND r.review_reason_code = 'LEGAL_HOLD_ACTIVE' " +
                "AND r.legal_hold = FALSE AND NOT EXISTS (SELECT 1 FROM data_retention_holds h " +
                "WHERE h.user_id = r.user_id AND (h.expires_at IS NULL OR h.expires_at > now()))")
                .executeUpdate();

        entityManager.createNativeQuery(
                "UPDATE data_erasure_requests r SET status = 'REVIEW_REQUIRED', " +
                "review_reason_code = 'STORAGE_DELETION_DEAD_LETTER', updated_at = now() " +
                "WHERE r.status IN ('PROCESSING','REVIEW_REQUIRED') AND EXISTS (" +
                "SELECT 1 FROM storage_deletion_outbox o WHERE o.erasure_request_id = r.id AND o.status = 'DEAD_LETTER')")
                .executeUpdate();

        entityManager.createNativeQuery(
                "UPDATE data_erasure_requests r SET " +
                "status = CASE WHEN r.manual_review_required THEN 'REVIEW_REQUIRED' ELSE 'COMPLETED' END, " +
                "completed_at = CASE WHEN r.manual_review_required THEN r.completed_at ELSE now() END, " +
                "review_reason_code = CASE WHEN r.manual_review_required AND r.review_reason_code IS NULL " +
                "THEN 'SHARED_OR_UNMAPPED_DATA_REQUIRES_REVIEW' ELSE r.review_reason_code END, updated_at = now() " +
                "WHERE r.status = 'PROCESSING' AND r.inventory_completed_at IS NOT NULL " +
                "AND NOT EXISTS (SELECT 1 FROM storage_deletion_outbox o WHERE o.erasure_request_id = r.id " +
                "AND o.status IN ('PENDING','PROCESSING','RETRY','DEAD_LETTER'))")
                .executeUpdate();
    }

    private void completeIfStorageFinished(UUID requestId) {
        entityManager.createNativeQuery(
                "UPDATE data_erasure_requests r SET " +
                "status = CASE WHEN r.manual_review_required THEN 'REVIEW_REQUIRED' ELSE 'COMPLETED' END, " +
                "completed_at = CASE WHEN r.manual_review_required THEN r.completed_at ELSE now() END, " +
                "review_reason_code = CASE WHEN r.manual_review_required AND r.review_reason_code IS NULL " +
                "THEN 'SHARED_OR_UNMAPPED_DATA_REQUIRES_REVIEW' ELSE r.review_reason_code END, updated_at = now() " +
                "WHERE r.id = :id AND NOT EXISTS (SELECT 1 FROM storage_deletion_outbox o WHERE o.erasure_request_id = r.id " +
                "AND o.status IN ('PENDING','PROCESSING','RETRY','DEAD_LETTER'))")
                .setParameter("id", requestId).executeUpdate();
    }

    private int enqueueUrlAssets(UUID ownerId, UUID requestId, String selectSql,
                                 String table, String column, String keyType, String sourceType) {
        List<?> rows = entityManager.createNativeQuery(selectSql)
                .setParameter("userId", ownerId).getResultList();
        int unmapped = 0;
        for (Object raw : rows) {
            Object[] row = (Object[]) raw;
            UUID assetId = (UUID) row[0];
            String url = (String) row[1];
            Optional<StorageObjectLocation> location = storageService.parseStorageObjectLocation(url);
            if (location.isPresent()) {
                StorageObjectLocation object = location.get();
                deletionOutbox.enqueueErasureObjectDeletion(requestId, ownerId,
                        "ERASURE:" + requestId + ":" + keyType + ":" + assetId,
                        sourceType, assetId, object.bucket(), object.objectPath());
                entityManager.createNativeQuery("UPDATE " + table + " SET " + column + " = NULL WHERE id = :id")
                        .setParameter("id", assetId).executeUpdate();
            } else if (url.matches("(?i)^https?://.*")
                    && !url.toLowerCase().contains("/storage/v1/object/")) {
                entityManager.createNativeQuery("UPDATE " + table + " SET " + column + " = NULL WHERE id = :id")
                        .setParameter("id", assetId).executeUpdate();
            } else {
                unmapped++;
            }
        }
        return unmapped;
    }

    private void delete(String sql, UUID userId) {
        entityManager.createNativeQuery(sql).setParameter("userId", userId).executeUpdate();
    }

    private long count(String sql, UUID userId) {
        return ((Number) entityManager.createNativeQuery(sql)
                .setParameter("userId", userId).getSingleResult()).longValue();
    }
}
 " +
                "AND thumbnail_url IS NULL")
                .setParameter("userId", userId).executeUpdate();
        entityManager.createNativeQuery(
                "UPDATE media_assets SET owner_id = NULL, title = 'Removed media', description = NULL, " +
                "visibility = 'PRIVATE', external_url = NULL " +
                "WHERE owner_id = :userId AND storage_path IS NULL AND COALESCE(storage_url, '') = '' " +
                "AND thumbnail_url IS NULL")
                .setParameter("userId", userId).executeUpdate();

        // Remove account-owned operational/profile data. Shared competition,
        // conversation, consent and audit records are deliberately preserved.
        delete("DELETE FROM trainer_athlete_assignments WHERE trainer_user_id = :userId", userId);
        delete("DELETE FROM training_program_assignments WHERE athlete_user_id = :userId OR trainer_user_id = :userId", userId);
        delete("DELETE FROM training_program_interest_requests WHERE athlete_user_id = :userId OR trainer_user_id = :userId", userId);
        delete("DELETE FROM team_memberships WHERE user_id = :userId", userId);
        delete("DELETE FROM organization_memberships WHERE user_id = :userId", userId);
        delete("DELETE FROM trainer_feedbacks WHERE player_id = :userId OR trainer_id = :userId", userId);
        delete("DELETE FROM trainer_follows WHERE player_id = :userId OR trainer_id = :userId", userId);
        delete("DELETE FROM user_friendships WHERE requester_id = :userId OR recipient_id = :userId OR user_high_id = :userId OR user_low_id = :userId", userId);
        delete("DELETE FROM user_blocks WHERE blocker_id = :userId OR blocked_id = :userId", userId);
        delete("DELETE FROM conversation_participants WHERE user_id = :userId", userId);
        delete("DELETE FROM event_participants WHERE user_id = :userId", userId);
        delete("DELETE FROM journal_entries WHERE player_id = :userId", userId);
        delete("DELETE FROM athlete_goals WHERE player_id = :userId", userId);
        delete("DELETE FROM athlete_badges WHERE player_id = :userId", userId);
        delete("DELETE FROM athlete_points WHERE player_id = :userId", userId);
        delete("DELETE FROM rankings WHERE player_id = :userId", userId);
        delete("DELETE FROM scout_saved_filters WHERE scout_id = :userId", userId);
        delete("DELETE FROM creator_certifications WHERE user_id = :userId AND COALESCE(cert_doc_url, '') = ''", userId);
        if (cvThumbUnmapped == 0) delete("DELETE FROM player_cv WHERE player_id = :userId", userId);
        delete("DELETE FROM scout_profiles WHERE user_id = :userId", userId);
        delete("DELETE FROM trainer_profiles WHERE user_id = :userId", userId);
        delete("DELETE FROM creator_profiles WHERE user_id = :userId", userId);
        delete("DELETE FROM athlete_sport_profiles WHERE athlete_user_id = :userId", userId);
        delete("DELETE FROM athlete_profiles ap WHERE ap.user_id = :userId " +
                "AND NOT EXISTS (SELECT 1 FROM guardian_relationships gr WHERE gr.athlete_user_id = ap.user_id)", userId);
        delete("DELETE FROM user_roles WHERE user_id = :userId", userId);
        delete("DELETE FROM notifications WHERE user_id = :userId", userId);
        delete("DELETE FROM device_tokens WHERE user_id = :userId", userId);
        delete("DELETE FROM email_action_tokens WHERE user_id = :userId", userId);
        delete("DELETE FROM auth_revoked_tokens WHERE user_id = :userId", userId);
        delete("DELETE FROM user_activity_logs WHERE user_id = :userId", userId);

        delete("DELETE FROM training_sessions WHERE player_id = :userId", userId);
        if (shotClips == 0) {
            // workout_sessions owns shot_events through ON DELETE CASCADE.
            delete("DELETE FROM workout_sessions WHERE player_id = :userId", userId);
            delete("DELETE FROM players WHERE id = :userId", userId);
        } else {
            // The schema does not record a bucket for these legacy clip paths.
            // Preserve their parent rows for manual Storage mapping, but scrub player PII.
            entityManager.createNativeQuery(
                    "UPDATE players SET birth_date = NULL, height_cm = NULL, weight_kg = NULL, level = NULL, " +
                    "dominant_hand = NULL, country = NULL, city = NULL, approximate_age = NULL, gender = NULL, " +
                    "wingspan_cm = NULL, vertical_jump_cm = NULL, preferred_position_id = NULL WHERE id = :userId")
                    .setParameter("userId", userId).executeUpdate();
            delete("DELETE FROM player_positions WHERE player_id = :userId", userId);
            delete("DELETE FROM game_matches WHERE player_id = :userId", userId);
        }

        entityManager.createNativeQuery("UPDATE exercises SET owner_id = NULL WHERE owner_id = :userId")
                .setParameter("userId", userId).executeUpdate();
        entityManager.createNativeQuery("UPDATE training_programs SET owner_id = NULL WHERE owner_id = :userId")
                .setParameter("userId", userId).executeUpdate();
        entityManager.createNativeQuery("UPDATE organizations SET created_by = NULL WHERE created_by = :userId")
                .setParameter("userId", userId).executeUpdate();
        entityManager.createNativeQuery("UPDATE event_locations SET created_by = NULL WHERE created_by = :userId")
                .setParameter("userId", userId).executeUpdate();
        entityManager.createNativeQuery(
                "UPDATE messages SET content = NULL, deleted_at = COALESCE(deleted_at, now()) " +
                "WHERE sender_id = :userId")
                .setParameter("userId", userId).executeUpdate();
        entityManager.createNativeQuery("UPDATE users SET verified_by = NULL WHERE verified_by = :userId")
                .setParameter("userId", userId).executeUpdate();

        entityManager.createNativeQuery(
                "UPDATE users SET username = 'deleted_' || replace(id::text, '-', ''), " +
                "email = 'deleted+' || id::text || '@invalid.mvpiq', password_hash = NULL, " +
                "display_name = 'Deleted account', verified = FALSE, verified_by = NULL, " +
                "verified_at = NULL, public_profile = FALSE, bio = NULL, " +
                "avatar_url = CASE WHEN COALESCE(avatar_url, '') = '' THEN NULL ELSE avatar_url END, " +
                "deleted_at = COALESCE(deleted_at, now()), " +
                "status = 'SUSPENDED', updated_at = now() WHERE id = :userId")
                .setParameter("userId", userId).executeUpdate();

        long sharedRecords = count(
                "SELECT " +
                "(SELECT COUNT(*) FROM guardian_relationships WHERE athlete_user_id = :userId OR guardian_user_id = :userId) + " +
                "(SELECT COUNT(*) FROM events WHERE creator_id = :userId) + " +
                "(SELECT COUNT(*) FROM official_feed_items WHERE author_id = :userId) + " +
                "(SELECT COUNT(*) FROM team_matches WHERE created_by = :userId) + " +
                "(SELECT COUNT(*) FROM team_match_reports WHERE created_by = :userId OR submitted_by = :userId OR confirmed_by = :userId) + " +
                "(SELECT COUNT(*) FROM team_match_callups WHERE created_by = :userId OR published_by = :userId) + " +
                "(SELECT COUNT(*) FROM team_match_callup_audits WHERE actor_id = :userId) + " +
                "(SELECT COUNT(*) FROM team_match_report_events WHERE actor_id = :userId) + " +
                "(SELECT COUNT(*) FROM creator_revenue_share WHERE creator_id = :userId)", userId) + messagesToReview + organizationsToReview;

        String reviewReason = null;
        if (unsupportedMedia > 0) reviewReason = "UNSUPPORTED_MEDIA_OR_DERIVATIVE";
        else if (avatarToReview > 0) reviewReason = "UNMAPPED_AVATAR_STORAGE";
        else if (creatorCertDocs > 0 || certUnmapped > 0) reviewReason = "UNMAPPED_CERTIFICATION_DOCUMENT";
        else if (cvThumbsToReview > 0 || cvThumbUnmapped > 0) reviewReason = "UNMAPPED_CV_HIGHLIGHT_THUMBNAIL";
        else if (avatarToReview > 0 || avatarUnmapped > 0) reviewReason = "UNMAPPED_AVATAR_STORAGE";
        else if (shotClips > 0) reviewReason = "UNMAPPED_SHOT_CLIP_BUCKET";
        else if (sharedRecords > 0) reviewReason = "SHARED_OR_LEGAL_RECORDS_RETAINED";

        entityManager.createNativeQuery(
                "UPDATE data_erasure_requests SET inventory_completed_at = now(), tombstoned_at = now(), " +
                "manual_review_required = (:reason IS NOT NULL), review_reason_code = :reason, " +
                "status = CASE WHEN :reason IS NULL THEN 'PROCESSING' ELSE 'REVIEW_REQUIRED' END, " +
                "updated_at = now() WHERE id = :id")
                .setParameter("reason", reviewReason)
                .setParameter("id", requestId)
                .executeUpdate();

        if (reviewReason == null) completeIfStorageFinished(requestId);
        LOG.infof("Account erasure inventory completed for request %s; status=%s",
                requestId, reviewReason == null ? "PROCESSING" : "REVIEW_REQUIRED");
    }

    @Transactional
    public void reconcile() {
        entityManager.createNativeQuery(
                "UPDATE data_erasure_requests r SET status = 'REVIEW_REQUIRED', " +
                "review_reason_code = 'LEGAL_HOLD_ACTIVE', updated_at = now() " +
                "WHERE r.status = 'PROCESSING' AND r.inventory_completed_at IS NOT NULL " +
                "AND (r.legal_hold = TRUE OR EXISTS (SELECT 1 FROM data_retention_holds h " +
                "WHERE h.user_id = r.user_id AND (h.expires_at IS NULL OR h.expires_at > now())))")
                .executeUpdate();

        entityManager.createNativeQuery(
                "UPDATE data_erasure_requests r SET " +
                "status = CASE WHEN r.inventory_completed_at IS NULL THEN 'RETRY' ELSE 'PROCESSING' END, " +
                "review_reason_code = NULL, started_at = NULL, next_attempt_at = now(), updated_at = now() " +
                "WHERE r.status = 'REVIEW_REQUIRED' AND r.review_reason_code = 'LEGAL_HOLD_ACTIVE' " +
                "AND r.legal_hold = FALSE AND NOT EXISTS (SELECT 1 FROM data_retention_holds h " +
                "WHERE h.user_id = r.user_id AND (h.expires_at IS NULL OR h.expires_at > now()))")
                .executeUpdate();

        entityManager.createNativeQuery(
                "UPDATE data_erasure_requests r SET status = 'REVIEW_REQUIRED', " +
                "review_reason_code = 'STORAGE_DELETION_DEAD_LETTER', updated_at = now() " +
                "WHERE r.status IN ('PROCESSING','REVIEW_REQUIRED') AND EXISTS (" +
                "SELECT 1 FROM storage_deletion_outbox o WHERE o.erasure_request_id = r.id AND o.status = 'DEAD_LETTER')")
                .executeUpdate();

        entityManager.createNativeQuery(
                "UPDATE data_erasure_requests r SET " +
                "status = CASE WHEN r.manual_review_required THEN 'REVIEW_REQUIRED' ELSE 'COMPLETED' END, " +
                "completed_at = CASE WHEN r.manual_review_required THEN r.completed_at ELSE now() END, " +
                "review_reason_code = CASE WHEN r.manual_review_required AND r.review_reason_code IS NULL " +
                "THEN 'SHARED_OR_UNMAPPED_DATA_REQUIRES_REVIEW' ELSE r.review_reason_code END, updated_at = now() " +
                "WHERE r.status = 'PROCESSING' AND r.inventory_completed_at IS NOT NULL " +
                "AND NOT EXISTS (SELECT 1 FROM storage_deletion_outbox o WHERE o.erasure_request_id = r.id " +
                "AND o.status IN ('PENDING','PROCESSING','RETRY','DEAD_LETTER'))")
                .executeUpdate();
    }

    private void completeIfStorageFinished(UUID requestId) {
        entityManager.createNativeQuery(
                "UPDATE data_erasure_requests r SET " +
                "status = CASE WHEN r.manual_review_required THEN 'REVIEW_REQUIRED' ELSE 'COMPLETED' END, " +
                "completed_at = CASE WHEN r.manual_review_required THEN r.completed_at ELSE now() END, " +
                "review_reason_code = CASE WHEN r.manual_review_required AND r.review_reason_code IS NULL " +
                "THEN 'SHARED_OR_UNMAPPED_DATA_REQUIRES_REVIEW' ELSE r.review_reason_code END, updated_at = now() " +
                "WHERE r.id = :id AND NOT EXISTS (SELECT 1 FROM storage_deletion_outbox o WHERE o.erasure_request_id = r.id " +
                "AND o.status IN ('PENDING','PROCESSING','RETRY','DEAD_LETTER'))")
                .setParameter("id", requestId).executeUpdate();
    }

    private int enqueueUrlAssets(UUID ownerId, UUID requestId, String selectSql,
                                 String table, String column, String keyType, String sourceType) {
        List<?> rows = entityManager.createNativeQuery(selectSql)
                .setParameter("userId", ownerId).getResultList();
        int unmapped = 0;
        for (Object raw : rows) {
            Object[] row = (Object[]) raw;
            UUID assetId = (UUID) row[0];
            String url = (String) row[1];
            Optional<StorageObjectLocation> location = storageService.parseStorageObjectLocation(url);
            if (location.isPresent()) {
                StorageObjectLocation object = location.get();
                deletionOutbox.enqueueErasureObjectDeletion(requestId, ownerId,
                        "ERASURE:" + requestId + ":" + keyType + ":" + assetId,
                        sourceType, assetId, object.bucket(), object.objectPath());
                entityManager.createNativeQuery("UPDATE " + table + " SET " + column + " = NULL WHERE id = :id")
                        .setParameter("id", assetId).executeUpdate();
            } else if (url.matches("(?i)^https?://.*")
                    && !url.toLowerCase().contains("/storage/v1/object/")) {
                entityManager.createNativeQuery("UPDATE " + table + " SET " + column + " = NULL WHERE id = :id")
                        .setParameter("id", assetId).executeUpdate();
            } else {
                unmapped++;
            }
        }
        return unmapped;
    }

    private void delete(String sql, UUID userId) {
        entityManager.createNativeQuery(sql).setParameter("userId", userId).executeUpdate();
    }

    private long count(String sql, UUID userId) {
        return ((Number) entityManager.createNativeQuery(sql)
                .setParameter("userId", userId).getSingleResult()).longValue();
    }
}
 " +
                "AND m.thumbnail_url IS NULL " +
                "ON CONFLICT (idempotency_key) DO NOTHING")
                .setParameter("requestId", requestId)
                .setParameter("userId", userId)
                .executeUpdate();

        long unsupportedMedia = count(
                "SELECT COUNT(*) FROM media_assets WHERE owner_id = :userId AND (" +
                "(storage_path IS NOT NULL AND (upper(COALESCE(storage_provider, '')) <> 'SUPABASE' OR storage_path ~* '^https?://')) " +
                "OR (upper(COALESCE(storage_provider, '')) = 'SUPABASE' AND storage_path IS NULL AND COALESCE(storage_url, '') <> '') " +
                "OR (upper(COALESCE(storage_provider, '')) <> 'SUPABASE' AND COALESCE(storage_url, '') <> '') " +
                "OR thumbnail_url IS NOT NULL)", userId);
        long avatarToReview = count("SELECT COUNT(*) FROM users WHERE id = :userId AND COALESCE(avatar_url, '') <> ''", userId);
        long creatorCertDocs = count("SELECT COUNT(*) FROM creator_certifications WHERE user_id = :userId AND COALESCE(cert_doc_url, '') <> ''", userId);
        long cvThumbsToReview = count(
                "SELECT COUNT(*) FROM player_cv_highlights h JOIN player_cv cv ON cv.id = h.cv_id " +
                "WHERE cv.player_id = :userId AND COALESCE(h.thumbnail_url, '') <> ''", userId);
        long shotClips = count(
                "SELECT COUNT(*) FROM shot_events se JOIN workout_sessions ws ON ws.id = se.workout_session_id " +
                "WHERE ws.player_id = :userId AND se.video_clip_path IS NOT NULL", userId);
        long messagesToReview = count("SELECT COUNT(*) FROM messages WHERE sender_id = :userId", userId);
        long organizationsToReview = count("SELECT COUNT(*) FROM organizations WHERE created_by = :userId", userId);

        // Only clear a Storage path after its exact object coordinates have been
        // durably enqueued. Unknown providers, URL-shaped paths and thumbnails
        // remain visible to the manual-review queue instead of being orphaned.
        entityManager.createNativeQuery(
                "UPDATE media_assets SET owner_id = NULL, title = 'Removed media', description = NULL, " +
                "visibility = 'PRIVATE', storage_url = '', storage_path = NULL, external_url = NULL " +
                "WHERE owner_id = :userId AND upper(COALESCE(storage_provider, '')) = 'SUPABASE' " +
                "AND storage_path IS NOT NULL AND storage_path !~* '^https?://' AND thumbnail_url IS NULL")
                .setParameter("userId", userId).executeUpdate();
        entityManager.createNativeQuery(
                "UPDATE media_assets SET owner_id = NULL, title = 'Removed media', description = NULL, " +
                "visibility = 'PRIVATE', external_url = NULL " +
                "WHERE owner_id = :userId AND storage_path IS NULL AND COALESCE(storage_url, '') = '' " +
                "AND thumbnail_url IS NULL")
                .setParameter("userId", userId).executeUpdate();

        // Remove account-owned operational/profile data. Shared competition,
        // conversation, consent and audit records are deliberately preserved.
        delete("DELETE FROM trainer_athlete_assignments WHERE trainer_user_id = :userId", userId);
        delete("DELETE FROM training_program_assignments WHERE athlete_user_id = :userId OR trainer_user_id = :userId", userId);
        delete("DELETE FROM training_program_interest_requests WHERE athlete_user_id = :userId OR trainer_user_id = :userId", userId);
        delete("DELETE FROM team_memberships WHERE user_id = :userId", userId);
        delete("DELETE FROM organization_memberships WHERE user_id = :userId", userId);
        delete("DELETE FROM trainer_feedbacks WHERE player_id = :userId OR trainer_id = :userId", userId);
        delete("DELETE FROM trainer_follows WHERE player_id = :userId OR trainer_id = :userId", userId);
        delete("DELETE FROM user_friendships WHERE requester_id = :userId OR recipient_id = :userId OR user_high_id = :userId OR user_low_id = :userId", userId);
        delete("DELETE FROM user_blocks WHERE blocker_id = :userId OR blocked_id = :userId", userId);
        delete("DELETE FROM conversation_participants WHERE user_id = :userId", userId);
        delete("DELETE FROM event_participants WHERE user_id = :userId", userId);
        delete("DELETE FROM journal_entries WHERE player_id = :userId", userId);
        delete("DELETE FROM athlete_goals WHERE player_id = :userId", userId);
        delete("DELETE FROM athlete_badges WHERE player_id = :userId", userId);
        delete("DELETE FROM athlete_points WHERE player_id = :userId", userId);
        delete("DELETE FROM rankings WHERE player_id = :userId", userId);
        delete("DELETE FROM scout_saved_filters WHERE scout_id = :userId", userId);
        delete("DELETE FROM creator_certifications WHERE user_id = :userId AND COALESCE(cert_doc_url, '') = ''", userId);
        if (cvThumbUnmapped == 0) delete("DELETE FROM player_cv WHERE player_id = :userId", userId);
        delete("DELETE FROM scout_profiles WHERE user_id = :userId", userId);
        delete("DELETE FROM trainer_profiles WHERE user_id = :userId", userId);
        delete("DELETE FROM creator_profiles WHERE user_id = :userId", userId);
        delete("DELETE FROM athlete_sport_profiles WHERE athlete_user_id = :userId", userId);
        delete("DELETE FROM athlete_profiles ap WHERE ap.user_id = :userId " +
                "AND NOT EXISTS (SELECT 1 FROM guardian_relationships gr WHERE gr.athlete_user_id = ap.user_id)", userId);
        delete("DELETE FROM user_roles WHERE user_id = :userId", userId);
        delete("DELETE FROM notifications WHERE user_id = :userId", userId);
        delete("DELETE FROM device_tokens WHERE user_id = :userId", userId);
        delete("DELETE FROM email_action_tokens WHERE user_id = :userId", userId);
        delete("DELETE FROM auth_revoked_tokens WHERE user_id = :userId", userId);
        delete("DELETE FROM user_activity_logs WHERE user_id = :userId", userId);

        delete("DELETE FROM training_sessions WHERE player_id = :userId", userId);
        if (shotClips == 0) {
            // workout_sessions owns shot_events through ON DELETE CASCADE.
            delete("DELETE FROM workout_sessions WHERE player_id = :userId", userId);
            delete("DELETE FROM players WHERE id = :userId", userId);
        } else {
            // The schema does not record a bucket for these legacy clip paths.
            // Preserve their parent rows for manual Storage mapping, but scrub player PII.
            entityManager.createNativeQuery(
                    "UPDATE players SET birth_date = NULL, height_cm = NULL, weight_kg = NULL, level = NULL, " +
                    "dominant_hand = NULL, country = NULL, city = NULL, approximate_age = NULL, gender = NULL, " +
                    "wingspan_cm = NULL, vertical_jump_cm = NULL, preferred_position_id = NULL WHERE id = :userId")
                    .setParameter("userId", userId).executeUpdate();
            delete("DELETE FROM player_positions WHERE player_id = :userId", userId);
            delete("DELETE FROM game_matches WHERE player_id = :userId", userId);
        }

        entityManager.createNativeQuery("UPDATE exercises SET owner_id = NULL WHERE owner_id = :userId")
                .setParameter("userId", userId).executeUpdate();
        entityManager.createNativeQuery("UPDATE training_programs SET owner_id = NULL WHERE owner_id = :userId")
                .setParameter("userId", userId).executeUpdate();
        entityManager.createNativeQuery("UPDATE organizations SET created_by = NULL WHERE created_by = :userId")
                .setParameter("userId", userId).executeUpdate();
        entityManager.createNativeQuery("UPDATE event_locations SET created_by = NULL WHERE created_by = :userId")
                .setParameter("userId", userId).executeUpdate();
        entityManager.createNativeQuery(
                "UPDATE messages SET content = NULL, deleted_at = COALESCE(deleted_at, now()) " +
                "WHERE sender_id = :userId")
                .setParameter("userId", userId).executeUpdate();
        entityManager.createNativeQuery("UPDATE users SET verified_by = NULL WHERE verified_by = :userId")
                .setParameter("userId", userId).executeUpdate();

        entityManager.createNativeQuery(
                "UPDATE users SET username = 'deleted_' || replace(id::text, '-', ''), " +
                "email = 'deleted+' || id::text || '@invalid.mvpiq', password_hash = NULL, " +
                "display_name = 'Deleted account', verified = FALSE, verified_by = NULL, " +
                "verified_at = NULL, public_profile = FALSE, bio = NULL, " +
                "avatar_url = CASE WHEN COALESCE(avatar_url, '') = '' THEN NULL ELSE avatar_url END, " +
                "deleted_at = COALESCE(deleted_at, now()), " +
                "status = 'SUSPENDED', updated_at = now() WHERE id = :userId")
                .setParameter("userId", userId).executeUpdate();

        long sharedRecords = count(
                "SELECT " +
                "(SELECT COUNT(*) FROM guardian_relationships WHERE athlete_user_id = :userId OR guardian_user_id = :userId) + " +
                "(SELECT COUNT(*) FROM events WHERE creator_id = :userId) + " +
                "(SELECT COUNT(*) FROM official_feed_items WHERE author_id = :userId) + " +
                "(SELECT COUNT(*) FROM team_matches WHERE created_by = :userId) + " +
                "(SELECT COUNT(*) FROM team_match_reports WHERE created_by = :userId OR submitted_by = :userId OR confirmed_by = :userId) + " +
                "(SELECT COUNT(*) FROM team_match_callups WHERE created_by = :userId OR published_by = :userId) + " +
                "(SELECT COUNT(*) FROM team_match_callup_audits WHERE actor_id = :userId) + " +
                "(SELECT COUNT(*) FROM team_match_report_events WHERE actor_id = :userId) + " +
                "(SELECT COUNT(*) FROM creator_revenue_share WHERE creator_id = :userId)", userId) + messagesToReview + organizationsToReview;

        String reviewReason = null;
        if (unsupportedMedia > 0) reviewReason = "UNSUPPORTED_MEDIA_OR_DERIVATIVE";
        else if (avatarToReview > 0) reviewReason = "UNMAPPED_AVATAR_STORAGE";
        else if (creatorCertDocs > 0 || certUnmapped > 0) reviewReason = "UNMAPPED_CERTIFICATION_DOCUMENT";
        else if (cvThumbsToReview > 0 || cvThumbUnmapped > 0) reviewReason = "UNMAPPED_CV_HIGHLIGHT_THUMBNAIL";
        else if (avatarToReview > 0 || avatarUnmapped > 0) reviewReason = "UNMAPPED_AVATAR_STORAGE";
        else if (shotClips > 0) reviewReason = "UNMAPPED_SHOT_CLIP_BUCKET";
        else if (sharedRecords > 0) reviewReason = "SHARED_OR_LEGAL_RECORDS_RETAINED";

        entityManager.createNativeQuery(
                "UPDATE data_erasure_requests SET inventory_completed_at = now(), tombstoned_at = now(), " +
                "manual_review_required = (:reason IS NOT NULL), review_reason_code = :reason, " +
                "status = CASE WHEN :reason IS NULL THEN 'PROCESSING' ELSE 'REVIEW_REQUIRED' END, " +
                "updated_at = now() WHERE id = :id")
                .setParameter("reason", reviewReason)
                .setParameter("id", requestId)
                .executeUpdate();

        if (reviewReason == null) completeIfStorageFinished(requestId);
        LOG.infof("Account erasure inventory completed for request %s; status=%s",
                requestId, reviewReason == null ? "PROCESSING" : "REVIEW_REQUIRED");
    }

    @Transactional
    public void reconcile() {
        entityManager.createNativeQuery(
                "UPDATE data_erasure_requests r SET status = 'REVIEW_REQUIRED', " +
                "review_reason_code = 'LEGAL_HOLD_ACTIVE', updated_at = now() " +
                "WHERE r.status = 'PROCESSING' AND r.inventory_completed_at IS NOT NULL " +
                "AND (r.legal_hold = TRUE OR EXISTS (SELECT 1 FROM data_retention_holds h " +
                "WHERE h.user_id = r.user_id AND (h.expires_at IS NULL OR h.expires_at > now())))")
                .executeUpdate();

        entityManager.createNativeQuery(
                "UPDATE data_erasure_requests r SET " +
                "status = CASE WHEN r.inventory_completed_at IS NULL THEN 'RETRY' ELSE 'PROCESSING' END, " +
                "review_reason_code = NULL, started_at = NULL, next_attempt_at = now(), updated_at = now() " +
                "WHERE r.status = 'REVIEW_REQUIRED' AND r.review_reason_code = 'LEGAL_HOLD_ACTIVE' " +
                "AND r.legal_hold = FALSE AND NOT EXISTS (SELECT 1 FROM data_retention_holds h " +
                "WHERE h.user_id = r.user_id AND (h.expires_at IS NULL OR h.expires_at > now()))")
                .executeUpdate();

        entityManager.createNativeQuery(
                "UPDATE data_erasure_requests r SET status = 'REVIEW_REQUIRED', " +
                "review_reason_code = 'STORAGE_DELETION_DEAD_LETTER', updated_at = now() " +
                "WHERE r.status IN ('PROCESSING','REVIEW_REQUIRED') AND EXISTS (" +
                "SELECT 1 FROM storage_deletion_outbox o WHERE o.erasure_request_id = r.id AND o.status = 'DEAD_LETTER')")
                .executeUpdate();

        entityManager.createNativeQuery(
                "UPDATE data_erasure_requests r SET " +
                "status = CASE WHEN r.manual_review_required THEN 'REVIEW_REQUIRED' ELSE 'COMPLETED' END, " +
                "completed_at = CASE WHEN r.manual_review_required THEN r.completed_at ELSE now() END, " +
                "review_reason_code = CASE WHEN r.manual_review_required AND r.review_reason_code IS NULL " +
                "THEN 'SHARED_OR_UNMAPPED_DATA_REQUIRES_REVIEW' ELSE r.review_reason_code END, updated_at = now() " +
                "WHERE r.status = 'PROCESSING' AND r.inventory_completed_at IS NOT NULL " +
                "AND NOT EXISTS (SELECT 1 FROM storage_deletion_outbox o WHERE o.erasure_request_id = r.id " +
                "AND o.status IN ('PENDING','PROCESSING','RETRY','DEAD_LETTER'))")
                .executeUpdate();
    }

    private void completeIfStorageFinished(UUID requestId) {
        entityManager.createNativeQuery(
                "UPDATE data_erasure_requests r SET " +
                "status = CASE WHEN r.manual_review_required THEN 'REVIEW_REQUIRED' ELSE 'COMPLETED' END, " +
                "completed_at = CASE WHEN r.manual_review_required THEN r.completed_at ELSE now() END, " +
                "review_reason_code = CASE WHEN r.manual_review_required AND r.review_reason_code IS NULL " +
                "THEN 'SHARED_OR_UNMAPPED_DATA_REQUIRES_REVIEW' ELSE r.review_reason_code END, updated_at = now() " +
                "WHERE r.id = :id AND NOT EXISTS (SELECT 1 FROM storage_deletion_outbox o WHERE o.erasure_request_id = r.id " +
                "AND o.status IN ('PENDING','PROCESSING','RETRY','DEAD_LETTER'))")
                .setParameter("id", requestId).executeUpdate();
    }

    private int enqueueUrlAssets(UUID ownerId, UUID requestId, String selectSql,
                                 String table, String column, String keyType, String sourceType) {
        List<?> rows = entityManager.createNativeQuery(selectSql)
                .setParameter("userId", ownerId).getResultList();
        int unmapped = 0;
        for (Object raw : rows) {
            Object[] row = (Object[]) raw;
            UUID assetId = (UUID) row[0];
            String url = (String) row[1];
            Optional<StorageObjectLocation> location = storageService.parseStorageObjectLocation(url);
            if (location.isPresent()) {
                StorageObjectLocation object = location.get();
                deletionOutbox.enqueueErasureObjectDeletion(requestId, ownerId,
                        "ERASURE:" + requestId + ":" + keyType + ":" + assetId,
                        sourceType, assetId, object.bucket(), object.objectPath());
                entityManager.createNativeQuery("UPDATE " + table + " SET " + column + " = NULL WHERE id = :id")
                        .setParameter("id", assetId).executeUpdate();
            } else if (url.matches("(?i)^https?://.*")
                    && !url.toLowerCase().contains("/storage/v1/object/")) {
                entityManager.createNativeQuery("UPDATE " + table + " SET " + column + " = NULL WHERE id = :id")
                        .setParameter("id", assetId).executeUpdate();
            } else {
                unmapped++;
            }
        }
        return unmapped;
    }

    private void delete(String sql, UUID userId) {
        entityManager.createNativeQuery(sql).setParameter("userId", userId).executeUpdate();
    }

    private long count(String sql, UUID userId) {
        return ((Number) entityManager.createNativeQuery(sql)
                .setParameter("userId", userId).getSingleResult()).longValue();
    }
}
))) " +
                "OR (upper(COALESCE(storage_provider, '')) = 'SUPABASE' AND storage_path IS NULL AND COALESCE(storage_url, '') <> '') " +
                "OR (upper(COALESCE(storage_provider, '')) <> 'SUPABASE' AND COALESCE(storage_url, '') <> '') " +
                "OR thumbnail_url IS NOT NULL)", userId);
        long avatarToReview = count("SELECT COUNT(*) FROM users WHERE id = :userId AND COALESCE(avatar_url, '') <> ''", userId);
        long creatorCertDocs = count("SELECT COUNT(*) FROM creator_certifications WHERE user_id = :userId AND COALESCE(cert_doc_url, '') <> ''", userId);
        long cvThumbsToReview = count(
                "SELECT COUNT(*) FROM player_cv_highlights h JOIN player_cv cv ON cv.id = h.cv_id " +
                "WHERE cv.player_id = :userId AND COALESCE(h.thumbnail_url, '') <> ''", userId);
        long shotClips = count(
                "SELECT COUNT(*) FROM shot_events se JOIN workout_sessions ws ON ws.id = se.workout_session_id " +
                "WHERE ws.player_id = :userId AND se.video_clip_path IS NOT NULL", userId);
        long messagesToReview = count("SELECT COUNT(*) FROM messages WHERE sender_id = :userId", userId);
        long organizationsToReview = count("SELECT COUNT(*) FROM organizations WHERE created_by = :userId", userId);

        // Only clear a Storage path after its exact object coordinates have been
        // durably enqueued. Unknown providers, URL-shaped paths and thumbnails
        // remain visible to the manual-review queue instead of being orphaned.
        entityManager.createNativeQuery(
                "UPDATE media_assets SET owner_id = NULL, title = 'Removed media', description = NULL, " +
                "visibility = 'PRIVATE', storage_url = '', storage_path = NULL, external_url = NULL " +
                "WHERE owner_id = :userId AND upper(COALESCE(storage_provider, '')) = 'SUPABASE' " +
                "AND storage_path IS NOT NULL AND storage_path !~* '^https?://' AND thumbnail_url IS NULL")
                .setParameter("userId", userId).executeUpdate();
        entityManager.createNativeQuery(
                "UPDATE media_assets SET owner_id = NULL, title = 'Removed media', description = NULL, " +
                "visibility = 'PRIVATE', external_url = NULL " +
                "WHERE owner_id = :userId AND storage_path IS NULL AND COALESCE(storage_url, '') = '' " +
                "AND thumbnail_url IS NULL")
                .setParameter("userId", userId).executeUpdate();

        // Remove account-owned operational/profile data. Shared competition,
        // conversation, consent and audit records are deliberately preserved.
        delete("DELETE FROM trainer_athlete_assignments WHERE trainer_user_id = :userId", userId);
        delete("DELETE FROM training_program_assignments WHERE athlete_user_id = :userId OR trainer_user_id = :userId", userId);
        delete("DELETE FROM training_program_interest_requests WHERE athlete_user_id = :userId OR trainer_user_id = :userId", userId);
        delete("DELETE FROM team_memberships WHERE user_id = :userId", userId);
        delete("DELETE FROM organization_memberships WHERE user_id = :userId", userId);
        delete("DELETE FROM trainer_feedbacks WHERE player_id = :userId OR trainer_id = :userId", userId);
        delete("DELETE FROM trainer_follows WHERE player_id = :userId OR trainer_id = :userId", userId);
        delete("DELETE FROM user_friendships WHERE requester_id = :userId OR recipient_id = :userId OR user_high_id = :userId OR user_low_id = :userId", userId);
        delete("DELETE FROM user_blocks WHERE blocker_id = :userId OR blocked_id = :userId", userId);
        delete("DELETE FROM conversation_participants WHERE user_id = :userId", userId);
        delete("DELETE FROM event_participants WHERE user_id = :userId", userId);
        delete("DELETE FROM journal_entries WHERE player_id = :userId", userId);
        delete("DELETE FROM athlete_goals WHERE player_id = :userId", userId);
        delete("DELETE FROM athlete_badges WHERE player_id = :userId", userId);
        delete("DELETE FROM athlete_points WHERE player_id = :userId", userId);
        delete("DELETE FROM rankings WHERE player_id = :userId", userId);
        delete("DELETE FROM scout_saved_filters WHERE scout_id = :userId", userId);
        delete("DELETE FROM creator_certifications WHERE user_id = :userId AND COALESCE(cert_doc_url, '') = ''", userId);
        if (cvThumbUnmapped == 0) delete("DELETE FROM player_cv WHERE player_id = :userId", userId);
        delete("DELETE FROM scout_profiles WHERE user_id = :userId", userId);
        delete("DELETE FROM trainer_profiles WHERE user_id = :userId", userId);
        delete("DELETE FROM creator_profiles WHERE user_id = :userId", userId);
        delete("DELETE FROM athlete_sport_profiles WHERE athlete_user_id = :userId", userId);
        delete("DELETE FROM athlete_profiles ap WHERE ap.user_id = :userId " +
                "AND NOT EXISTS (SELECT 1 FROM guardian_relationships gr WHERE gr.athlete_user_id = ap.user_id)", userId);
        delete("DELETE FROM user_roles WHERE user_id = :userId", userId);
        delete("DELETE FROM notifications WHERE user_id = :userId", userId);
        delete("DELETE FROM device_tokens WHERE user_id = :userId", userId);
        delete("DELETE FROM email_action_tokens WHERE user_id = :userId", userId);
        delete("DELETE FROM auth_revoked_tokens WHERE user_id = :userId", userId);
        delete("DELETE FROM user_activity_logs WHERE user_id = :userId", userId);

        delete("DELETE FROM training_sessions WHERE player_id = :userId", userId);
        if (shotClips == 0) {
            // workout_sessions owns shot_events through ON DELETE CASCADE.
            delete("DELETE FROM workout_sessions WHERE player_id = :userId", userId);
            delete("DELETE FROM players WHERE id = :userId", userId);
        } else {
            // The schema does not record a bucket for these legacy clip paths.
            // Preserve their parent rows for manual Storage mapping, but scrub player PII.
            entityManager.createNativeQuery(
                    "UPDATE players SET birth_date = NULL, height_cm = NULL, weight_kg = NULL, level = NULL, " +
                    "dominant_hand = NULL, country = NULL, city = NULL, approximate_age = NULL, gender = NULL, " +
                    "wingspan_cm = NULL, vertical_jump_cm = NULL, preferred_position_id = NULL WHERE id = :userId")
                    .setParameter("userId", userId).executeUpdate();
            delete("DELETE FROM player_positions WHERE player_id = :userId", userId);
            delete("DELETE FROM game_matches WHERE player_id = :userId", userId);
        }

        entityManager.createNativeQuery("UPDATE exercises SET owner_id = NULL WHERE owner_id = :userId")
                .setParameter("userId", userId).executeUpdate();
        entityManager.createNativeQuery("UPDATE training_programs SET owner_id = NULL WHERE owner_id = :userId")
                .setParameter("userId", userId).executeUpdate();
        entityManager.createNativeQuery("UPDATE organizations SET created_by = NULL WHERE created_by = :userId")
                .setParameter("userId", userId).executeUpdate();
        entityManager.createNativeQuery("UPDATE event_locations SET created_by = NULL WHERE created_by = :userId")
                .setParameter("userId", userId).executeUpdate();
        entityManager.createNativeQuery(
                "UPDATE messages SET content = NULL, deleted_at = COALESCE(deleted_at, now()) " +
                "WHERE sender_id = :userId")
                .setParameter("userId", userId).executeUpdate();
        entityManager.createNativeQuery("UPDATE users SET verified_by = NULL WHERE verified_by = :userId")
                .setParameter("userId", userId).executeUpdate();

        entityManager.createNativeQuery(
                "UPDATE users SET username = 'deleted_' || replace(id::text, '-', ''), " +
                "email = 'deleted+' || id::text || '@invalid.mvpiq', password_hash = NULL, " +
                "display_name = 'Deleted account', verified = FALSE, verified_by = NULL, " +
                "verified_at = NULL, public_profile = FALSE, bio = NULL, " +
                "avatar_url = CASE WHEN COALESCE(avatar_url, '') = '' THEN NULL ELSE avatar_url END, " +
                "deleted_at = COALESCE(deleted_at, now()), " +
                "status = 'SUSPENDED', updated_at = now() WHERE id = :userId")
                .setParameter("userId", userId).executeUpdate();

        long sharedRecords = count(
                "SELECT " +
                "(SELECT COUNT(*) FROM guardian_relationships WHERE athlete_user_id = :userId OR guardian_user_id = :userId) + " +
                "(SELECT COUNT(*) FROM events WHERE creator_id = :userId) + " +
                "(SELECT COUNT(*) FROM official_feed_items WHERE author_id = :userId) + " +
                "(SELECT COUNT(*) FROM team_matches WHERE created_by = :userId) + " +
                "(SELECT COUNT(*) FROM team_match_reports WHERE created_by = :userId OR submitted_by = :userId OR confirmed_by = :userId) + " +
                "(SELECT COUNT(*) FROM team_match_callups WHERE created_by = :userId OR published_by = :userId) + " +
                "(SELECT COUNT(*) FROM team_match_callup_audits WHERE actor_id = :userId) + " +
                "(SELECT COUNT(*) FROM team_match_report_events WHERE actor_id = :userId) + " +
                "(SELECT COUNT(*) FROM creator_revenue_share WHERE creator_id = :userId)", userId) + messagesToReview + organizationsToReview;

        String reviewReason = null;
        if (unsupportedMedia > 0) reviewReason = "UNSUPPORTED_MEDIA_OR_DERIVATIVE";
        else if (avatarToReview > 0) reviewReason = "UNMAPPED_AVATAR_STORAGE";
        else if (creatorCertDocs > 0 || certUnmapped > 0) reviewReason = "UNMAPPED_CERTIFICATION_DOCUMENT";
        else if (cvThumbsToReview > 0 || cvThumbUnmapped > 0) reviewReason = "UNMAPPED_CV_HIGHLIGHT_THUMBNAIL";
        else if (avatarToReview > 0 || avatarUnmapped > 0) reviewReason = "UNMAPPED_AVATAR_STORAGE";
        else if (shotClips > 0) reviewReason = "UNMAPPED_SHOT_CLIP_BUCKET";
        else if (sharedRecords > 0) reviewReason = "SHARED_OR_LEGAL_RECORDS_RETAINED";

        entityManager.createNativeQuery(
                "UPDATE data_erasure_requests SET inventory_completed_at = now(), tombstoned_at = now(), " +
                "manual_review_required = (:reason IS NOT NULL), review_reason_code = :reason, " +
                "status = CASE WHEN :reason IS NULL THEN 'PROCESSING' ELSE 'REVIEW_REQUIRED' END, " +
                "updated_at = now() WHERE id = :id")
                .setParameter("reason", reviewReason)
                .setParameter("id", requestId)
                .executeUpdate();

        if (reviewReason == null) completeIfStorageFinished(requestId);
        LOG.infof("Account erasure inventory completed for request %s; status=%s",
                requestId, reviewReason == null ? "PROCESSING" : "REVIEW_REQUIRED");
    }

    @Transactional
    public void reconcile() {
        entityManager.createNativeQuery(
                "UPDATE data_erasure_requests r SET status = 'REVIEW_REQUIRED', " +
                "review_reason_code = 'LEGAL_HOLD_ACTIVE', updated_at = now() " +
                "WHERE r.status = 'PROCESSING' AND r.inventory_completed_at IS NOT NULL " +
                "AND (r.legal_hold = TRUE OR EXISTS (SELECT 1 FROM data_retention_holds h " +
                "WHERE h.user_id = r.user_id AND (h.expires_at IS NULL OR h.expires_at > now())))")
                .executeUpdate();

        entityManager.createNativeQuery(
                "UPDATE data_erasure_requests r SET " +
                "status = CASE WHEN r.inventory_completed_at IS NULL THEN 'RETRY' ELSE 'PROCESSING' END, " +
                "review_reason_code = NULL, started_at = NULL, next_attempt_at = now(), updated_at = now() " +
                "WHERE r.status = 'REVIEW_REQUIRED' AND r.review_reason_code = 'LEGAL_HOLD_ACTIVE' " +
                "AND r.legal_hold = FALSE AND NOT EXISTS (SELECT 1 FROM data_retention_holds h " +
                "WHERE h.user_id = r.user_id AND (h.expires_at IS NULL OR h.expires_at > now()))")
                .executeUpdate();

        entityManager.createNativeQuery(
                "UPDATE data_erasure_requests r SET status = 'REVIEW_REQUIRED', " +
                "review_reason_code = 'STORAGE_DELETION_DEAD_LETTER', updated_at = now() " +
                "WHERE r.status IN ('PROCESSING','REVIEW_REQUIRED') AND EXISTS (" +
                "SELECT 1 FROM storage_deletion_outbox o WHERE o.erasure_request_id = r.id AND o.status = 'DEAD_LETTER')")
                .executeUpdate();

        entityManager.createNativeQuery(
                "UPDATE data_erasure_requests r SET " +
                "status = CASE WHEN r.manual_review_required THEN 'REVIEW_REQUIRED' ELSE 'COMPLETED' END, " +
                "completed_at = CASE WHEN r.manual_review_required THEN r.completed_at ELSE now() END, " +
                "review_reason_code = CASE WHEN r.manual_review_required AND r.review_reason_code IS NULL " +
                "THEN 'SHARED_OR_UNMAPPED_DATA_REQUIRES_REVIEW' ELSE r.review_reason_code END, updated_at = now() " +
                "WHERE r.status = 'PROCESSING' AND r.inventory_completed_at IS NOT NULL " +
                "AND NOT EXISTS (SELECT 1 FROM storage_deletion_outbox o WHERE o.erasure_request_id = r.id " +
                "AND o.status IN ('PENDING','PROCESSING','RETRY','DEAD_LETTER'))")
                .executeUpdate();
    }

    private void completeIfStorageFinished(UUID requestId) {
        entityManager.createNativeQuery(
                "UPDATE data_erasure_requests r SET " +
                "status = CASE WHEN r.manual_review_required THEN 'REVIEW_REQUIRED' ELSE 'COMPLETED' END, " +
                "completed_at = CASE WHEN r.manual_review_required THEN r.completed_at ELSE now() END, " +
                "review_reason_code = CASE WHEN r.manual_review_required AND r.review_reason_code IS NULL " +
                "THEN 'SHARED_OR_UNMAPPED_DATA_REQUIRES_REVIEW' ELSE r.review_reason_code END, updated_at = now() " +
                "WHERE r.id = :id AND NOT EXISTS (SELECT 1 FROM storage_deletion_outbox o WHERE o.erasure_request_id = r.id " +
                "AND o.status IN ('PENDING','PROCESSING','RETRY','DEAD_LETTER'))")
                .setParameter("id", requestId).executeUpdate();
    }

    private int enqueueUrlAssets(UUID ownerId, UUID requestId, String selectSql,
                                 String table, String column, String keyType, String sourceType) {
        List<?> rows = entityManager.createNativeQuery(selectSql)
                .setParameter("userId", ownerId).getResultList();
        int unmapped = 0;
        for (Object raw : rows) {
            Object[] row = (Object[]) raw;
            UUID assetId = (UUID) row[0];
            String url = (String) row[1];
            Optional<StorageObjectLocation> location = storageService.parseStorageObjectLocation(url);
            if (location.isPresent()) {
                StorageObjectLocation object = location.get();
                deletionOutbox.enqueueErasureObjectDeletion(requestId, ownerId,
                        "ERASURE:" + requestId + ":" + keyType + ":" + assetId,
                        sourceType, assetId, object.bucket(), object.objectPath());
                entityManager.createNativeQuery("UPDATE " + table + " SET " + column + " = NULL WHERE id = :id")
                        .setParameter("id", assetId).executeUpdate();
            } else if (url.matches("(?i)^https?://.*")
                    && !url.toLowerCase().contains("/storage/v1/object/")) {
                entityManager.createNativeQuery("UPDATE " + table + " SET " + column + " = NULL WHERE id = :id")
                        .setParameter("id", assetId).executeUpdate();
            } else {
                unmapped++;
            }
        }
        return unmapped;
    }

    private void delete(String sql, UUID userId) {
        entityManager.createNativeQuery(sql).setParameter("userId", userId).executeUpdate();
    }

    private long count(String sql, UUID userId) {
        return ((Number) entityManager.createNativeQuery(sql)
                .setParameter("userId", userId).getSingleResult()).longValue();
    }
}
 " +
                "AND m.thumbnail_url IS NULL " +
                "ON CONFLICT (idempotency_key) DO NOTHING")
                .setParameter("requestId", requestId)
                .setParameter("userId", userId)
                .executeUpdate();

        long unsupportedMedia = count(
                "SELECT COUNT(*) FROM media_assets WHERE owner_id = :userId AND (" +
                "(storage_path IS NOT NULL AND (upper(COALESCE(storage_provider, '')) <> 'SUPABASE' OR storage_path ~* '^https?://')) " +
                "OR (upper(COALESCE(storage_provider, '')) = 'SUPABASE' AND storage_path IS NULL AND COALESCE(storage_url, '') <> '') " +
                "OR (upper(COALESCE(storage_provider, '')) <> 'SUPABASE' AND COALESCE(storage_url, '') <> '') " +
                "OR thumbnail_url IS NOT NULL)", userId);
        long avatarToReview = count("SELECT COUNT(*) FROM users WHERE id = :userId AND COALESCE(avatar_url, '') <> ''", userId);
        long creatorCertDocs = count("SELECT COUNT(*) FROM creator_certifications WHERE user_id = :userId AND COALESCE(cert_doc_url, '') <> ''", userId);
        long cvThumbsToReview = count(
                "SELECT COUNT(*) FROM player_cv_highlights h JOIN player_cv cv ON cv.id = h.cv_id " +
                "WHERE cv.player_id = :userId AND COALESCE(h.thumbnail_url, '') <> ''", userId);
        long shotClips = count(
                "SELECT COUNT(*) FROM shot_events se JOIN workout_sessions ws ON ws.id = se.workout_session_id " +
                "WHERE ws.player_id = :userId AND se.video_clip_path IS NOT NULL", userId);
        long messagesToReview = count("SELECT COUNT(*) FROM messages WHERE sender_id = :userId", userId);
        long organizationsToReview = count("SELECT COUNT(*) FROM organizations WHERE created_by = :userId", userId);

        // Only clear a Storage path after its exact object coordinates have been
        // durably enqueued. Unknown providers, URL-shaped paths and thumbnails
        // remain visible to the manual-review queue instead of being orphaned.
        entityManager.createNativeQuery(
                "UPDATE media_assets SET owner_id = NULL, title = 'Removed media', description = NULL, " +
                "visibility = 'PRIVATE', storage_url = '', storage_path = NULL, external_url = NULL " +
                "WHERE owner_id = :userId AND upper(COALESCE(storage_provider, '')) = 'SUPABASE' " +
                "AND storage_path IS NOT NULL AND storage_path !~* '^https?://' AND thumbnail_url IS NULL")
                .setParameter("userId", userId).executeUpdate();
        entityManager.createNativeQuery(
                "UPDATE media_assets SET owner_id = NULL, title = 'Removed media', description = NULL, " +
                "visibility = 'PRIVATE', external_url = NULL " +
                "WHERE owner_id = :userId AND storage_path IS NULL AND COALESCE(storage_url, '') = '' " +
                "AND thumbnail_url IS NULL")
                .setParameter("userId", userId).executeUpdate();

        // Remove account-owned operational/profile data. Shared competition,
        // conversation, consent and audit records are deliberately preserved.
        delete("DELETE FROM trainer_athlete_assignments WHERE trainer_user_id = :userId", userId);
        delete("DELETE FROM training_program_assignments WHERE athlete_user_id = :userId OR trainer_user_id = :userId", userId);
        delete("DELETE FROM training_program_interest_requests WHERE athlete_user_id = :userId OR trainer_user_id = :userId", userId);
        delete("DELETE FROM team_memberships WHERE user_id = :userId", userId);
        delete("DELETE FROM organization_memberships WHERE user_id = :userId", userId);
        delete("DELETE FROM trainer_feedbacks WHERE player_id = :userId OR trainer_id = :userId", userId);
        delete("DELETE FROM trainer_follows WHERE player_id = :userId OR trainer_id = :userId", userId);
        delete("DELETE FROM user_friendships WHERE requester_id = :userId OR recipient_id = :userId OR user_high_id = :userId OR user_low_id = :userId", userId);
        delete("DELETE FROM user_blocks WHERE blocker_id = :userId OR blocked_id = :userId", userId);
        delete("DELETE FROM conversation_participants WHERE user_id = :userId", userId);
        delete("DELETE FROM event_participants WHERE user_id = :userId", userId);
        delete("DELETE FROM journal_entries WHERE player_id = :userId", userId);
        delete("DELETE FROM athlete_goals WHERE player_id = :userId", userId);
        delete("DELETE FROM athlete_badges WHERE player_id = :userId", userId);
        delete("DELETE FROM athlete_points WHERE player_id = :userId", userId);
        delete("DELETE FROM rankings WHERE player_id = :userId", userId);
        delete("DELETE FROM scout_saved_filters WHERE scout_id = :userId", userId);
        delete("DELETE FROM creator_certifications WHERE user_id = :userId AND COALESCE(cert_doc_url, '') = ''", userId);
        if (cvThumbUnmapped == 0) delete("DELETE FROM player_cv WHERE player_id = :userId", userId);
        delete("DELETE FROM scout_profiles WHERE user_id = :userId", userId);
        delete("DELETE FROM trainer_profiles WHERE user_id = :userId", userId);
        delete("DELETE FROM creator_profiles WHERE user_id = :userId", userId);
        delete("DELETE FROM athlete_sport_profiles WHERE athlete_user_id = :userId", userId);
        delete("DELETE FROM athlete_profiles ap WHERE ap.user_id = :userId " +
                "AND NOT EXISTS (SELECT 1 FROM guardian_relationships gr WHERE gr.athlete_user_id = ap.user_id)", userId);
        delete("DELETE FROM user_roles WHERE user_id = :userId", userId);
        delete("DELETE FROM notifications WHERE user_id = :userId", userId);
        delete("DELETE FROM device_tokens WHERE user_id = :userId", userId);
        delete("DELETE FROM email_action_tokens WHERE user_id = :userId", userId);
        delete("DELETE FROM auth_revoked_tokens WHERE user_id = :userId", userId);
        delete("DELETE FROM user_activity_logs WHERE user_id = :userId", userId);

        delete("DELETE FROM training_sessions WHERE player_id = :userId", userId);
        if (shotClips == 0) {
            // workout_sessions owns shot_events through ON DELETE CASCADE.
            delete("DELETE FROM workout_sessions WHERE player_id = :userId", userId);
            delete("DELETE FROM players WHERE id = :userId", userId);
        } else {
            // The schema does not record a bucket for these legacy clip paths.
            // Preserve their parent rows for manual Storage mapping, but scrub player PII.
            entityManager.createNativeQuery(
                    "UPDATE players SET birth_date = NULL, height_cm = NULL, weight_kg = NULL, level = NULL, " +
                    "dominant_hand = NULL, country = NULL, city = NULL, approximate_age = NULL, gender = NULL, " +
                    "wingspan_cm = NULL, vertical_jump_cm = NULL, preferred_position_id = NULL WHERE id = :userId")
                    .setParameter("userId", userId).executeUpdate();
            delete("DELETE FROM player_positions WHERE player_id = :userId", userId);
            delete("DELETE FROM game_matches WHERE player_id = :userId", userId);
        }

        entityManager.createNativeQuery("UPDATE exercises SET owner_id = NULL WHERE owner_id = :userId")
                .setParameter("userId", userId).executeUpdate();
        entityManager.createNativeQuery("UPDATE training_programs SET owner_id = NULL WHERE owner_id = :userId")
                .setParameter("userId", userId).executeUpdate();
        entityManager.createNativeQuery("UPDATE organizations SET created_by = NULL WHERE created_by = :userId")
                .setParameter("userId", userId).executeUpdate();
        entityManager.createNativeQuery("UPDATE event_locations SET created_by = NULL WHERE created_by = :userId")
                .setParameter("userId", userId).executeUpdate();
        entityManager.createNativeQuery(
                "UPDATE messages SET content = NULL, deleted_at = COALESCE(deleted_at, now()) " +
                "WHERE sender_id = :userId")
                .setParameter("userId", userId).executeUpdate();
        entityManager.createNativeQuery("UPDATE users SET verified_by = NULL WHERE verified_by = :userId")
                .setParameter("userId", userId).executeUpdate();

        entityManager.createNativeQuery(
                "UPDATE users SET username = 'deleted_' || replace(id::text, '-', ''), " +
                "email = 'deleted+' || id::text || '@invalid.mvpiq', password_hash = NULL, " +
                "display_name = 'Deleted account', verified = FALSE, verified_by = NULL, " +
                "verified_at = NULL, public_profile = FALSE, bio = NULL, " +
                "avatar_url = CASE WHEN COALESCE(avatar_url, '') = '' THEN NULL ELSE avatar_url END, " +
                "deleted_at = COALESCE(deleted_at, now()), " +
                "status = 'SUSPENDED', updated_at = now() WHERE id = :userId")
                .setParameter("userId", userId).executeUpdate();

        long sharedRecords = count(
                "SELECT " +
                "(SELECT COUNT(*) FROM guardian_relationships WHERE athlete_user_id = :userId OR guardian_user_id = :userId) + " +
                "(SELECT COUNT(*) FROM events WHERE creator_id = :userId) + " +
                "(SELECT COUNT(*) FROM official_feed_items WHERE author_id = :userId) + " +
                "(SELECT COUNT(*) FROM team_matches WHERE created_by = :userId) + " +
                "(SELECT COUNT(*) FROM team_match_reports WHERE created_by = :userId OR submitted_by = :userId OR confirmed_by = :userId) + " +
                "(SELECT COUNT(*) FROM team_match_callups WHERE created_by = :userId OR published_by = :userId) + " +
                "(SELECT COUNT(*) FROM team_match_callup_audits WHERE actor_id = :userId) + " +
                "(SELECT COUNT(*) FROM team_match_report_events WHERE actor_id = :userId) + " +
                "(SELECT COUNT(*) FROM creator_revenue_share WHERE creator_id = :userId)", userId) + messagesToReview + organizationsToReview;

        String reviewReason = null;
        if (unsupportedMedia > 0) reviewReason = "UNSUPPORTED_MEDIA_OR_DERIVATIVE";
        else if (avatarToReview > 0) reviewReason = "UNMAPPED_AVATAR_STORAGE";
        else if (creatorCertDocs > 0 || certUnmapped > 0) reviewReason = "UNMAPPED_CERTIFICATION_DOCUMENT";
        else if (cvThumbsToReview > 0 || cvThumbUnmapped > 0) reviewReason = "UNMAPPED_CV_HIGHLIGHT_THUMBNAIL";
        else if (avatarToReview > 0 || avatarUnmapped > 0) reviewReason = "UNMAPPED_AVATAR_STORAGE";
        else if (shotClips > 0) reviewReason = "UNMAPPED_SHOT_CLIP_BUCKET";
        else if (sharedRecords > 0) reviewReason = "SHARED_OR_LEGAL_RECORDS_RETAINED";

        entityManager.createNativeQuery(
                "UPDATE data_erasure_requests SET inventory_completed_at = now(), tombstoned_at = now(), " +
                "manual_review_required = (:reason IS NOT NULL), review_reason_code = :reason, " +
                "status = CASE WHEN :reason IS NULL THEN 'PROCESSING' ELSE 'REVIEW_REQUIRED' END, " +
                "updated_at = now() WHERE id = :id")
                .setParameter("reason", reviewReason)
                .setParameter("id", requestId)
                .executeUpdate();

        if (reviewReason == null) completeIfStorageFinished(requestId);
        LOG.infof("Account erasure inventory completed for request %s; status=%s",
                requestId, reviewReason == null ? "PROCESSING" : "REVIEW_REQUIRED");
    }

    @Transactional
    public void reconcile() {
        entityManager.createNativeQuery(
                "UPDATE data_erasure_requests r SET status = 'REVIEW_REQUIRED', " +
                "review_reason_code = 'LEGAL_HOLD_ACTIVE', updated_at = now() " +
                "WHERE r.status = 'PROCESSING' AND r.inventory_completed_at IS NOT NULL " +
                "AND (r.legal_hold = TRUE OR EXISTS (SELECT 1 FROM data_retention_holds h " +
                "WHERE h.user_id = r.user_id AND (h.expires_at IS NULL OR h.expires_at > now())))")
                .executeUpdate();

        entityManager.createNativeQuery(
                "UPDATE data_erasure_requests r SET " +
                "status = CASE WHEN r.inventory_completed_at IS NULL THEN 'RETRY' ELSE 'PROCESSING' END, " +
                "review_reason_code = NULL, started_at = NULL, next_attempt_at = now(), updated_at = now() " +
                "WHERE r.status = 'REVIEW_REQUIRED' AND r.review_reason_code = 'LEGAL_HOLD_ACTIVE' " +
                "AND r.legal_hold = FALSE AND NOT EXISTS (SELECT 1 FROM data_retention_holds h " +
                "WHERE h.user_id = r.user_id AND (h.expires_at IS NULL OR h.expires_at > now()))")
                .executeUpdate();

        entityManager.createNativeQuery(
                "UPDATE data_erasure_requests r SET status = 'REVIEW_REQUIRED', " +
                "review_reason_code = 'STORAGE_DELETION_DEAD_LETTER', updated_at = now() " +
                "WHERE r.status IN ('PROCESSING','REVIEW_REQUIRED') AND EXISTS (" +
                "SELECT 1 FROM storage_deletion_outbox o WHERE o.erasure_request_id = r.id AND o.status = 'DEAD_LETTER')")
                .executeUpdate();

        entityManager.createNativeQuery(
                "UPDATE data_erasure_requests r SET " +
                "status = CASE WHEN r.manual_review_required THEN 'REVIEW_REQUIRED' ELSE 'COMPLETED' END, " +
                "completed_at = CASE WHEN r.manual_review_required THEN r.completed_at ELSE now() END, " +
                "review_reason_code = CASE WHEN r.manual_review_required AND r.review_reason_code IS NULL " +
                "THEN 'SHARED_OR_UNMAPPED_DATA_REQUIRES_REVIEW' ELSE r.review_reason_code END, updated_at = now() " +
                "WHERE r.status = 'PROCESSING' AND r.inventory_completed_at IS NOT NULL " +
                "AND NOT EXISTS (SELECT 1 FROM storage_deletion_outbox o WHERE o.erasure_request_id = r.id " +
                "AND o.status IN ('PENDING','PROCESSING','RETRY','DEAD_LETTER'))")
                .executeUpdate();
    }

    private void completeIfStorageFinished(UUID requestId) {
        entityManager.createNativeQuery(
                "UPDATE data_erasure_requests r SET " +
                "status = CASE WHEN r.manual_review_required THEN 'REVIEW_REQUIRED' ELSE 'COMPLETED' END, " +
                "completed_at = CASE WHEN r.manual_review_required THEN r.completed_at ELSE now() END, " +
                "review_reason_code = CASE WHEN r.manual_review_required AND r.review_reason_code IS NULL " +
                "THEN 'SHARED_OR_UNMAPPED_DATA_REQUIRES_REVIEW' ELSE r.review_reason_code END, updated_at = now() " +
                "WHERE r.id = :id AND NOT EXISTS (SELECT 1 FROM storage_deletion_outbox o WHERE o.erasure_request_id = r.id " +
                "AND o.status IN ('PENDING','PROCESSING','RETRY','DEAD_LETTER'))")
                .setParameter("id", requestId).executeUpdate();
    }

    private int enqueueUrlAssets(UUID ownerId, UUID requestId, String selectSql,
                                 String table, String column, String keyType, String sourceType) {
        List<?> rows = entityManager.createNativeQuery(selectSql)
                .setParameter("userId", ownerId).getResultList();
        int unmapped = 0;
        for (Object raw : rows) {
            Object[] row = (Object[]) raw;
            UUID assetId = (UUID) row[0];
            String url = (String) row[1];
            Optional<StorageObjectLocation> location = storageService.parseStorageObjectLocation(url);
            if (location.isPresent()) {
                StorageObjectLocation object = location.get();
                deletionOutbox.enqueueErasureObjectDeletion(requestId, ownerId,
                        "ERASURE:" + requestId + ":" + keyType + ":" + assetId,
                        sourceType, assetId, object.bucket(), object.objectPath());
                entityManager.createNativeQuery("UPDATE " + table + " SET " + column + " = NULL WHERE id = :id")
                        .setParameter("id", assetId).executeUpdate();
            } else if (url.matches("(?i)^https?://.*")
                    && !url.toLowerCase().contains("/storage/v1/object/")) {
                entityManager.createNativeQuery("UPDATE " + table + " SET " + column + " = NULL WHERE id = :id")
                        .setParameter("id", assetId).executeUpdate();
            } else {
                unmapped++;
            }
        }
        return unmapped;
    }

    private void delete(String sql, UUID userId) {
        entityManager.createNativeQuery(sql).setParameter("userId", userId).executeUpdate();
    }

    private long count(String sql, UUID userId) {
        return ((Number) entityManager.createNativeQuery(sql)
                .setParameter("userId", userId).getSingleResult()).longValue();
    }
}
