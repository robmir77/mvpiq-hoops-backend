package com.mvpiq.service;

import com.mvpiq.model.ConsentRecord;
import com.mvpiq.model.GuardianRelationship;
import com.mvpiq.model.MediaAsset;
import com.mvpiq.model.Player;
import com.mvpiq.model.User;
import com.mvpiq.repositories.ConsentRecordRepository;
import com.mvpiq.repositories.GuardianRelationshipRepository;
import com.mvpiq.repositories.MediaAssetRepository;
import com.mvpiq.repositories.UserRepository;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import jakarta.transaction.Transactional;
import jakarta.ws.rs.BadRequestException;
import jakarta.ws.rs.ForbiddenException;
import jakarta.ws.rs.NotFoundException;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Response;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.UUID;

@ApplicationScoped
public class MediaPublicationConsentService {
    public static final String CONSENT_TYPE = "MEDIA_PUBLICATION";
    private static final String EVIDENCE_PREFIX = "media-asset:";

    @Inject EntityManager entityManager;
    @Inject MediaAssetRepository mediaRepository;
    @Inject ConsentRecordRepository consentRepository;
    @Inject GuardianRelationshipRepository guardianRepository;
    @Inject UserRepository userRepository;
    @ConfigProperty(name = "supabase.bucket.private-videos", defaultValue = "private-videos")
    String privateVideosBucket = "private-videos";

    @Transactional
    public ConsentRecord grant(UUID mediaId, UUID actorId, String policyVersion, UUID guardianRelationshipId) {
        if (policyVersion == null || policyVersion.isBlank() || policyVersion.length() > 80)
            throw new BadRequestException("A valid publication policy version is required");
        MediaAsset media = requireMediaForUpdate(mediaId);
        if (!"SUPABASE".equalsIgnoreCase(media.getStorageProvider())
                || media.getStoragePath() == null || !privateVideosBucket.equals(media.getStorageBucket())) {
            throw new WebApplicationException("Only media stored in the private video bucket can be published.",
                    Response.Status.CONFLICT);
        }
        User subject = userRepository.findById(media.getOwnerId());
        User actor = userRepository.findById(actorId);
        if (subject == null || actor == null || subject.getDeletedAt() != null || actor.getDeletedAt() != null
                || !"ACTIVE".equals(subject.getStatus()) || !"ACTIVE".equals(actor.getStatus()))
            throw new NotFoundException("Active media owner and consent actor are required");
        GuardianRelationship guardian = requireConsentAuthority(subject, actor, guardianRelationshipId);
        ConsentRecord latest = consentRepository.findLatestForEvidence(subject.getId(), CONSENT_TYPE, evidenceReference(mediaId));
        if (latest != null && "GRANTED".equals(latest.getStatus()))
            throw new WebApplicationException("Publication consent is already active for this video.", Response.Status.CONFLICT);
        ConsentRecord event = ConsentRecord.builder()
                .subject(subject).consentType(CONSENT_TYPE).policyVersion(policyVersion.trim())
                .status("GRANTED").eventBy(actor).guardianRelationship(guardian)
                .source("MOBILE_APP").evidenceReference(evidenceReference(mediaId))
                .occurredAt(OffsetDateTime.now()).build();
        consentRepository.persist(event);
        media.setVisibility("PUBLIC");
        return event;
    }

    @Transactional
    public ConsentRecord revoke(UUID mediaId, UUID actorId) {
        MediaAsset media = requireMediaForUpdate(mediaId);
        User subject = userRepository.findById(media.getOwnerId());
        User actor = userRepository.findById(actorId);
        if (subject == null || actor == null) throw new NotFoundException("Media owner not found");
        ConsentRecord latest = consentRepository.findLatestForEvidence(subject.getId(), CONSENT_TYPE, evidenceReference(mediaId));
        if (latest == null || !"GRANTED".equals(latest.getStatus()))
            throw new WebApplicationException("There is no active publication consent to revoke.", Response.Status.CONFLICT);
        GuardianRelationship guardian = latest.getGuardianRelationship();
        if (guardian != null) {
            UUID guardianId = guardian.getGuardian() == null ? null : guardian.getGuardian().getId();
            if (!actorId.equals(guardianId) && !actorId.equals(subject.getId()))
                throw new ForbiddenException("Only the athlete or verified guardian can revoke publication consent.");
        } else if (!actorId.equals(subject.getId())) {
            throw new ForbiddenException("Only the media owner can revoke publication consent.");
        }
        ConsentRecord event = ConsentRecord.builder()
                .subject(subject).consentType(CONSENT_TYPE).policyVersion(latest.getPolicyVersion())
                .status("REVOKED").eventBy(actor).guardianRelationship(guardian)
                .source("MOBILE_APP").evidenceReference(evidenceReference(mediaId))
                .occurredAt(OffsetDateTime.now()).build();
        consentRepository.persist(event);
        media.setVisibility("PRIVATE");
        return event;
    }

    /**
     * Appends a revocation whenever the latest ledger event is GRANTED, even if
     * the guardian relationship has since become invalid and consent is no longer
     * considered active for publication filtering.
     */
    @Transactional
    public void revokeIfGranted(UUID mediaId, UUID actorId) {
        MediaAsset media = requireMediaForUpdate(mediaId);
        User subject = userRepository.findById(media.getOwnerId());
        if (subject == null) throw new NotFoundException("Media owner not found");
        ConsentRecord latest = consentRepository.findLatestForEvidence(
                subject.getId(), CONSENT_TYPE, evidenceReference(mediaId));
        if (latest != null && "GRANTED".equals(latest.getStatus())) {
            revoke(mediaId, actorId);
        }
    }

    @Transactional
    public boolean hasActiveConsent(MediaAsset media) {
        if (media == null || media.getOwnerId() == null || media.getId() == null) return false;
        ConsentRecord latest = consentRepository.findLatestForEvidence(
                media.getOwnerId(), CONSENT_TYPE, evidenceReference(media.getId()));
        if (latest == null || !"GRANTED".equals(latest.getStatus())) return false;
        GuardianRelationship guardian = latest.getGuardianRelationship();
        User subject = latest.getSubject();
        if (!(subject instanceof Player player) || player.getBirthDate() == null) return false;
        boolean minor = player.getBirthDate().isAfter(LocalDate.now().minusYears(18));
        if (minor != (guardian != null)) return false;
        if (guardian == null) {
            return latest.getEventBy() != null && subject.getId().equals(latest.getEventBy().getId());
        }
        UUID guardianId = guardian.getGuardian() == null ? null : guardian.getGuardian().getId();
        return "VERIFIED".equals(guardian.getStatus())
                && guardian.getVerifiedAt() != null && guardian.getVerifiedBy() != null
                && guardian.getAcceptedAt() != null && guardian.getAcceptedBy() != null
                && guardianId != null && latest.getEventBy() != null
                && guardianId.equals(latest.getEventBy().getId());
    }

    private MediaAsset requireMediaForUpdate(UUID mediaId) {
        if (mediaId == null) throw new BadRequestException("Media is required");
        // Serialize grant/revoke operations per asset. Without this row lock,
        // two concurrent grants can both observe no active event and append
        // competing GRANTED ledger entries.
        entityManager.createNativeQuery("SELECT id FROM media_assets WHERE id = :mediaId FOR UPDATE")
                .setParameter("mediaId", mediaId).getSingleResult();
        MediaAsset media = mediaRepository.findById(mediaId);
        if (media == null) throw new NotFoundException("Media not found");
        return media;
    }

    private MediaAsset requireMedia(UUID mediaId) {
        if (mediaId == null) throw new BadRequestException("Media is required");
        MediaAsset media = mediaRepository.findById(mediaId);
        if (media == null) throw new NotFoundException("Media not found");
        return media;
    }

    private GuardianRelationship requireConsentAuthority(User subject, User actor, UUID guardianRelationshipId) {
        if (!(subject instanceof Player player) || player.getBirthDate() == null)
            throw new ForbiddenException("A recorded player birth date is required before publication can be authorized.");
        LocalDate today = LocalDate.now();
        if (player.getBirthDate().isAfter(today)) throw new BadRequestException("Player birth date cannot be in the future.");
        boolean minor = player.getBirthDate().isAfter(today.minusYears(18));
        if (!minor) {
            if (!subject.getId().equals(actor.getId()) || guardianRelationshipId != null)
                throw new ForbiddenException("Only the adult media owner may grant publication consent.");
            return null;
        }
        if (guardianRelationshipId == null || subject.getId().equals(actor.getId()))
            throw new ForbiddenException("A verified guardian must grant publication consent for a minor.");
        GuardianRelationship guardian = guardianRepository.findById(guardianRelationshipId);
        if (guardian == null || !"VERIFIED".equals(guardian.getStatus())
                || guardian.getVerifiedAt() == null || guardian.getVerifiedBy() == null
                || guardian.getAcceptedAt() == null || guardian.getAcceptedBy() == null
                || guardian.getGuardian() == null || !actor.getId().equals(guardian.getGuardian().getId())
                || guardian.getAthlete() == null || !subject.getId().equals(guardian.getAthlete().getUserId())) {
            throw new ForbiddenException("The actor is not the verified guardian of this athlete.");
        }
        UUID requestedBy = guardian.getRequestedBy() == null ? null : guardian.getRequestedBy().getId();
        UUID acceptedBy = guardian.getAcceptedBy().getId();
        boolean bilateral = (subject.getId().equals(requestedBy) && actor.getId().equals(acceptedBy))
                || (actor.getId().equals(requestedBy) && subject.getId().equals(acceptedBy));
        if (!bilateral) throw new ForbiddenException("Bilateral guardian relationship acceptance is required.");
        return guardian;
    }

    private String evidenceReference(UUID mediaId) {
        return EVIDENCE_PREFIX + mediaId;
    }
}
