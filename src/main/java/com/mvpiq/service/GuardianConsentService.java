package com.mvpiq.service;

import com.mvpiq.model.*;
import com.mvpiq.repositories.*;
import com.mvpiq.service.notification.NotificationService;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import jakarta.ws.rs.BadRequestException;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.ForbiddenException;
import jakarta.ws.rs.NotFoundException;

import java.time.OffsetDateTime;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@ApplicationScoped
public class GuardianConsentService {
    public static final String TRAINER_DATA_ACCESS = "TRAINER_DATA_ACCESS";
    private static final Set<String> CONSENT_TYPES = Set.of(TRAINER_DATA_ACCESS);
    private static final Set<String> CONSENT_STATUSES = Set.of("GRANTED", "REVOKED", "DENIED");

    @Inject GuardianRelationshipRepository guardianRepository;
    @Inject ConsentRecordRepository consentRepository;
    @Inject MediaAssetRepository mediaAssetRepository;
    @Inject AthleteProfileRepository athleteRepository;
    @Inject UserRepository userRepository;
    @Inject UserRoleRepository userRoleRepository;
    @Inject TrainerAthleteAssignmentRepository trainerAssignments;
    @Inject TrainingProgramInterestRequestRepository interestRequests;
    @Inject NotificationService notificationService;

    @Transactional
    public GuardianRelationship requestRelationship(UUID athleteId, UUID actorId, UUID guardianId, String relationshipType) {
        if (athleteId == null || actorId == null) throw new BadRequestException("Athlete and authenticated actor are required");
        if (relationshipType == null || relationshipType.isBlank() || relationshipType.length() > 40)
            throw new BadRequestException("A valid relationshipType is required");

        UUID resolvedGuardianId;
        if (athleteId.equals(actorId)) {
            if (guardianId == null) throw new BadRequestException("guardianId is required when the athlete creates the request");
            resolvedGuardianId = guardianId;
        } else if (guardianId == null || actorId.equals(guardianId)) {
            resolvedGuardianId = actorId;
        } else {
            throw new ForbiddenException("Only the athlete or the proposed guardian can request this relationship");
        }

        if (athleteId.equals(resolvedGuardianId)) throw new BadRequestException("An athlete cannot be their own guardian");
        AthleteProfile athlete = athleteRepository.findById(athleteId);
        User athleteUser = userRepository.findById(athleteId);
        if (athlete == null || athleteUser == null || athleteUser.getDeletedAt() != null || !"ACTIVE".equals(athleteUser.getStatus()))
            throw new NotFoundException("Active athlete profile not found");
        User guardian = userRepository.findById(resolvedGuardianId);
        if (guardian == null || guardian.getDeletedAt() != null || !"ACTIVE".equals(guardian.getStatus()))
            throw new NotFoundException("Active guardian account not found");
        User actor = userRepository.findById(actorId);
        if (actor == null || actor.getDeletedAt() != null || !"ACTIVE".equals(actor.getStatus()))
            throw new NotFoundException("Active authenticated account not found");
        GuardianRelationship existing = guardianRepository
                .find("athlete.userId = ?1 and guardian.id = ?2 and status in ('PENDING','VERIFIED')",
                        athleteId, resolvedGuardianId).firstResult();
        if (existing != null) throw new WebApplicationException("A pending or verified guardian relationship already exists", jakarta.ws.rs.core.Response.Status.CONFLICT);

        GuardianRelationship relationship = GuardianRelationship.builder()
                .athlete(athlete)
                .guardian(guardian)
                .relationshipType(relationshipType.trim())
                .status("PENDING")
                .requestedBy(actor)
                .build();
        guardianRepository.persist(relationship);
        UUID counterpartId = athleteId.equals(actorId) ? resolvedGuardianId : athleteId;
        String requesterName = actor.getDisplayName() == null || actor.getDisplayName().isBlank()
                ? "Un account" : actor.getDisplayName();
        notificationService.sendGuardianRelationshipNotification(
                counterpartId, relationship.getId(), "Richiesta di collegamento tutela",
                requesterName + " ha richiesto il collegamento atleta-genitore/tutore. Conferma la richiesta nelle Impostazioni.",
                "REQUESTED");
        return relationship;
    }

    @Transactional
    public GuardianRelationship acceptRelationship(UUID relationshipId, UUID actorId) {
        GuardianRelationship relationship = guardianRepository.findById(relationshipId);
        if (relationship == null) throw new NotFoundException("Guardian relationship not found");
        if (!"PENDING".equals(relationship.getStatus()))
            throw new WebApplicationException("Only pending relationships can be accepted", jakarta.ws.rs.core.Response.Status.CONFLICT);
        UUID athleteId = relationship.getAthlete().getUserId();
        UUID guardianId = relationship.getGuardian().getId();
        if (!actorId.equals(athleteId) && !actorId.equals(guardianId))
            throw new ForbiddenException("Only the athlete or proposed guardian can accept this relationship");
        if (relationship.getRequestedBy() != null && actorId.equals(relationship.getRequestedBy().getId()))
            throw new ForbiddenException("The person who requested the relationship cannot accept it");
        if (relationship.getAcceptedAt() != null || relationship.getAcceptedBy() != null)
            throw new WebApplicationException("Guardian relationship has already been accepted", jakarta.ws.rs.core.Response.Status.CONFLICT);
        User actor = userRepository.findById(actorId);
        if (actor == null || actor.getDeletedAt() != null || !"ACTIVE".equals(actor.getStatus()))
            throw new NotFoundException("Active authenticated account not found");
        relationship.setAcceptedBy(actor);
        relationship.setAcceptedAt(OffsetDateTime.now());
        if (relationship.getRequestedBy() != null) {
            notificationService.sendGuardianRelationshipNotification(
                    relationship.getRequestedBy().getId(), relationship.getId(),
                    "Richiesta tutela confermata",
                    "L’altra persona ha confermato il collegamento. La relazione è ora in attesa della verifica amministrativa.",
                    "ACCEPTED");
        }
        return relationship;
    }

    @Transactional
    public GuardianRelationship verifyRelationship(UUID relationshipId, UUID adminId, String verificationReference) {
        GuardianRelationship relationship = guardianRepository.findById(relationshipId);
        if (relationship == null) throw new NotFoundException("Guardian relationship not found");
        if (!"PENDING".equals(relationship.getStatus()))
            throw new WebApplicationException("Only pending relationships can be verified", jakarta.ws.rs.core.Response.Status.CONFLICT);
        User athleteUser = relationship.getAthlete() == null ? null : relationship.getAthlete().getUser();
        User guardianUser = relationship.getGuardian();
        if (athleteUser == null || athleteUser.getDeletedAt() != null || !"ACTIVE".equals(athleteUser.getStatus())
                || guardianUser == null || guardianUser.getDeletedAt() != null || !"ACTIVE".equals(guardianUser.getStatus())
                || !isMinorAthlete(athleteUser)) {
            throw new ForbiddenException("Guardian relationships can only be verified for active athletes under 18 with a recorded birth date and active guardian accounts");
        }
        UUID athleteUserId = relationship.getAthlete().getUserId();
        UUID guardianUserId = guardianUser.getId();
        UUID requestedById = relationship.getRequestedBy() == null ? null : relationship.getRequestedBy().getId();
        UUID acceptedById = relationship.getAcceptedBy() == null ? null : relationship.getAcceptedBy().getId();
        boolean bilateralAcceptance = (athleteUserId.equals(requestedById) && guardianUserId.equals(acceptedById))
                || (guardianUserId.equals(requestedById) && athleteUserId.equals(acceptedById));
        if (relationship.getAcceptedAt() == null || !bilateralAcceptance) {
            throw new ForbiddenException("The other party must accept the guardian relationship before administrative verification");
        }
        if (verificationReference == null || verificationReference.isBlank() || verificationReference.length() > 500)
            throw new BadRequestException("A verification reference is required after off-platform identity and authority checks");
        if (adminId.equals(athleteUserId) || adminId.equals(guardianUserId)) {
            throw new ForbiddenException("An administrator who is a party to the guardian relationship cannot verify it");
        }
        User admin = userRepository.findById(adminId);
        if (admin == null || admin.getDeletedAt() != null || !"ACTIVE".equals(admin.getStatus()))
            throw new NotFoundException("Active administrator account not found");
        relationship.setStatus("VERIFIED");
        relationship.setVerifiedBy(admin);
        relationship.setVerifiedAt(OffsetDateTime.now());
        relationship.setVerificationReference(verificationReference.trim());
        String athleteName = relationship.getAthlete().getUser().getDisplayName();
        String guardianName = relationship.getGuardian().getDisplayName();
        notificationService.sendGuardianRelationshipNotification(
                relationship.getAthlete().getUserId(), relationship.getId(),
                "Relazione di tutela verificata",
                "La relazione con " + (guardianName == null ? "il genitore/tutore" : guardianName) + " è stata verificata.",
                "VERIFIED");
        notificationService.sendGuardianRelationshipNotification(
                relationship.getGuardian().getId(), relationship.getId(),
                "Relazione di tutela verificata",
                "La relazione con " + (athleteName == null ? "l’atleta" : athleteName) + " è stata verificata.",
                "VERIFIED");
        return relationship;
    }

    @Transactional
    public GuardianRelationship rejectRelationship(UUID relationshipId, UUID adminId, String rejectionReason) {
        GuardianRelationship relationship = guardianRepository.findById(relationshipId);
        if (relationship == null) throw new NotFoundException("Guardian relationship not found");
        if (!"PENDING".equals(relationship.getStatus()))
            throw new WebApplicationException("Only pending relationships can be rejected", jakarta.ws.rs.core.Response.Status.CONFLICT);
        User athleteUser = relationship.getAthlete() == null ? null : relationship.getAthlete().getUser();
        User guardianUser = relationship.getGuardian();
        if (athleteUser == null || athleteUser.getDeletedAt() != null || !"ACTIVE".equals(athleteUser.getStatus())
                || guardianUser == null || guardianUser.getDeletedAt() != null || !"ACTIVE".equals(guardianUser.getStatus())
                || !isMinorAthlete(athleteUser)) {
            throw new ForbiddenException("Guardian relationships can only be decided for active athletes under 18 with active guardian accounts");
        }
        UUID athleteUserId = relationship.getAthlete().getUserId();
        UUID guardianUserId = guardianUser.getId();
        UUID requestedById = relationship.getRequestedBy() == null ? null : relationship.getRequestedBy().getId();
        UUID acceptedById = relationship.getAcceptedBy() == null ? null : relationship.getAcceptedBy().getId();
        boolean bilateralAcceptance = (athleteUserId.equals(requestedById) && guardianUserId.equals(acceptedById))
                || (guardianUserId.equals(requestedById) && athleteUserId.equals(acceptedById));
        if (relationship.getAcceptedAt() == null || !bilateralAcceptance)
            throw new ForbiddenException("The other party must accept the guardian relationship before administrative rejection");
        if (rejectionReason == null || rejectionReason.isBlank() || rejectionReason.trim().length() < 5
                || rejectionReason.trim().length() > 500)
            throw new BadRequestException("A rejection reason between 5 and 500 characters is required");
        if (adminId == null || adminId.equals(athleteUserId) || adminId.equals(guardianUserId))
            throw new ForbiddenException("An administrator who is a party to the guardian relationship cannot reject it");
        User admin = userRepository.findById(adminId);
        if (admin == null || admin.getDeletedAt() != null || !"ACTIVE".equals(admin.getStatus()))
            throw new NotFoundException("Active administrator account not found");

        relationship.setStatus("REJECTED");
        relationship.setRejectedBy(admin);
        relationship.setRejectedAt(OffsetDateTime.now());
        relationship.setRejectionReason(rejectionReason.trim());
        String athleteName = athleteUser.getDisplayName();
        String guardianName = guardianUser.getDisplayName();
        notificationService.sendGuardianRelationshipNotification(
                athleteUserId, relationship.getId(), "Richiesta di tutela respinta",
                "La richiesta di collegamento con " + (guardianName == null ? "il genitore/tutore" : guardianName)
                        + " non è stata approvata. Motivo: " + rejectionReason.trim(),
                "REJECTED");
        notificationService.sendGuardianRelationshipNotification(
                guardianUserId, relationship.getId(), "Richiesta di tutela respinta",
                "La richiesta di collegamento con " + (athleteName == null ? "l’atleta" : athleteName)
                        + " non è stata approvata. Motivo: " + rejectionReason.trim(),
                "REJECTED");
        return relationship;
    }

    @Transactional
    public GuardianRelationship revokeRelationship(UUID relationshipId, UUID actorId, boolean admin) {
        GuardianRelationship relationship = guardianRepository.findById(relationshipId);
        if (relationship == null) throw new NotFoundException("Guardian relationship not found");
        UUID athleteId = relationship.getAthlete().getUserId();
        UUID guardianId = relationship.getGuardian().getId();
        if (!admin && !actorId.equals(athleteId) && !actorId.equals(guardianId))
            throw new ForbiddenException("Only the athlete, linked guardian, or administrator can revoke this relationship");
        if ("REVOKED".equals(relationship.getStatus()) || "REJECTED".equals(relationship.getStatus()))
            throw new WebApplicationException("Guardian relationship is already closed", jakarta.ws.rs.core.Response.Status.CONFLICT);
        relationship.setStatus("REVOKED");
        User actor = userRepository.findById(actorId);
        if (actor == null || actor.getDeletedAt() != null || !"ACTIVE".equals(actor.getStatus()))
            throw new NotFoundException("Active authenticated account not found");
        UUID subjectId = relationship.getAthlete().getUserId();
        java.util.Set<UUID> trainersToRevoke = new java.util.HashSet<>();
        for (ConsentRecord prior : consentRepository.findByGuardianRelationship(relationshipId)) {
            if (prior.getTrainer() != null) trainersToRevoke.add(prior.getTrainer().getId());
        }
        for (ConsentRecord prior : consentRepository.findByGuardianRelationship(relationshipId, MediaPublicationConsentService.CONSENT_TYPE)) {
            String reference = prior.getEvidenceReference();
            if (reference == null || !reference.startsWith("media-asset:")) continue;
            ConsentRecord latest = consentRepository.findLatestForEvidence(
                    subjectId, MediaPublicationConsentService.CONSENT_TYPE, reference);
            if (latest == null || !"GRANTED".equals(latest.getStatus())
                    || latest.getGuardianRelationship() == null
                    || !relationshipId.equals(latest.getGuardianRelationship().getId())) continue;
            try {
                UUID mediaId = UUID.fromString(reference.substring("media-asset:".length()));
                var media = mediaAssetRepository.findById(mediaId);
                if (media != null) media.setVisibility("PRIVATE");
            } catch (IllegalArgumentException ignored) {
                // Invalid historical evidence references are not treated as consent for an asset.
            }
            consentRepository.persist(ConsentRecord.builder()
                    .subject(relationship.getAthlete().getUser())
                    .consentType(MediaPublicationConsentService.CONSENT_TYPE)
                    .policyVersion(latest.getPolicyVersion())
                    .status("REVOKED")
                    .eventBy(actor)
                    .guardianRelationship(relationship)
                    .source("GUARDIAN_RELATIONSHIP_REVOKED")
                    .evidenceReference(reference)
                    .occurredAt(OffsetDateTime.now())
                    .build());
        }
        for (UUID trainerId : trainersToRevoke) {
            ConsentRecord latest = consentRepository.findLatestForTrainer(subjectId, TRAINER_DATA_ACCESS, trainerId);
            if (latest == null || !"GRANTED".equals(latest.getStatus())
                    || latest.getGuardianRelationship() == null
                    || !relationshipId.equals(latest.getGuardianRelationship().getId())) continue;
            ConsentRecord revoked = ConsentRecord.builder()
                    .subject(relationship.getAthlete().getUser())
                    .consentType(TRAINER_DATA_ACCESS)
                    .trainer(latest.getTrainer())
                    .policyVersion(latest.getPolicyVersion())
                    .status("REVOKED")
                    .eventBy(actor)
                    .guardianRelationship(relationship)
                    .source("GUARDIAN_RELATIONSHIP_REVOKED")
                    .evidenceReference("guardian-relationship-revoked:" + relationshipId)
                    .occurredAt(OffsetDateTime.now())
                    .build();
            consentRepository.persist(revoked);
            var activeAssignment = trainerAssignments.findActiveAssignment(trainerId, subjectId);
            if (activeAssignment != null) {
                activeAssignment.setStatus("REVOKED");
                activeAssignment.setEndsAt(OffsetDateTime.now());
            }
            notificationService.sendTrainerDataAccessConsentNotification(
                    trainerId, subjectId, relationship.getAthlete().getUser().getDisplayName(), false);
        }
        UUID athleteUserId = relationship.getAthlete().getUserId();
        UUID guardianUserId = relationship.getGuardian().getId();
        String revokedBy = actor.getDisplayName() == null ? "Un utente autorizzato" : actor.getDisplayName();
        if (!actorId.equals(athleteUserId)) {
            notificationService.sendGuardianRelationshipNotification(
                    athleteUserId, relationship.getId(), "Relazione di tutela revocata",
                    revokedBy + " ha revocato la relazione di tutela. I consensi collegati sono stati disattivati.",
                    "REVOKED");
        }
        if (!actorId.equals(guardianUserId)) {
            notificationService.sendGuardianRelationshipNotification(
                    guardianUserId, relationship.getId(), "Relazione di tutela revocata",
                    revokedBy + " ha revocato la relazione di tutela. I consensi collegati sono stati disattivati.",
                    "REVOKED");
        }
        return relationship;
    }

    @Transactional
    public ConsentRecord appendConsent(UUID athleteId, UUID actorId, String consentType, UUID trainerId, String policyVersion,
                                       String status, UUID guardianRelationshipId, String evidenceReference) {
        if (athleteId == null || actorId == null) throw new BadRequestException("Athlete and authenticated actor are required");
        if (consentType == null || !CONSENT_TYPES.contains(consentType)) throw new BadRequestException("Unsupported consentType");
        if (TRAINER_DATA_ACCESS.equals(consentType) && trainerId == null)
            throw new BadRequestException("trainerId is required for trainer data access consent");
        if (policyVersion == null || policyVersion.isBlank() || policyVersion.length() > 80)
            throw new BadRequestException("A valid policyVersion is required");
        if (status == null || !CONSENT_STATUSES.contains(status)) throw new BadRequestException("status must be GRANTED, DENIED, or REVOKED");
        if (evidenceReference != null && evidenceReference.length() > 500)
            throw new BadRequestException("evidenceReference is too long");

        User athlete = userRepository.findById(athleteId);
        if (athlete == null || athlete.getDeletedAt() != null || !"ACTIVE".equals(athlete.getStatus()))
            throw new NotFoundException("Active athlete account not found");
        User actor = userRepository.findById(actorId);
        if (actor == null || actor.getDeletedAt() != null || !"ACTIVE".equals(actor.getStatus()))
            throw new NotFoundException("Active authenticated account not found");
        User trainer = userRepository.findById(trainerId);
        if (trainer == null || trainer.getDeletedAt() != null || !"ACTIVE".equals(trainer.getStatus()))
            throw new NotFoundException("Trainer account not found");
        boolean trainerRole = userRoleRepository.findByUserId(trainerId).stream()
                .anyMatch(role -> role.getRole() != null && "TRAINER".equals(role.getRole().getCode()));
        if (!trainerRole) throw new NotFoundException("Trainer account not found");

        if ("GRANTED".equals(status)) {
            if (evidenceReference == null || !evidenceReference.startsWith("training-program-interest:")) {
                throw new BadRequestException("An accepted program interest request is required before granting trainer access");
            }
            UUID interestRequestId;
            try {
                interestRequestId = UUID.fromString(evidenceReference.substring("training-program-interest:".length()));
            } catch (IllegalArgumentException ex) {
                throw new BadRequestException("Invalid program interest reference");
            }
            TrainingProgramInterestRequest acceptedRequest = interestRequests.findById(interestRequestId);
            if (acceptedRequest == null || !"ACCEPTED".equals(acceptedRequest.getStatus())
                    || !athleteId.equals(acceptedRequest.getAthlete().getId())
                    || !trainerId.equals(acceptedRequest.getTrainer().getId())) {
                throw new ForbiddenException("The accepted interest request does not match this athlete and trainer");
            }
        }

        boolean minor = isMinorAthlete(athlete);
        GuardianRelationship guardianRelationship = null;
        if (minor) {
            if (athleteId.equals(actorId) || guardianRelationshipId == null) {
                throw new ForbiddenException("A verified guardian must provide consent for athletes under 18");
            }
            guardianRelationship = guardianRepository.findById(guardianRelationshipId);
            if (guardianRelationship == null
                    || !"VERIFIED".equals(guardianRelationship.getStatus())
                    || guardianRelationship.getVerifiedAt() == null
                    || guardianRelationship.getVerifiedBy() == null
                    || guardianRelationship.getAcceptedAt() == null
                    || guardianRelationship.getAcceptedBy() == null
                    || guardianRelationship.getRequestedBy() == null
                    || guardianRelationship.getVerificationReference() == null
                    || guardianRelationship.getVerificationReference().isBlank()
                    || guardianRelationship.getAthlete() == null
                    || guardianRelationship.getGuardian() == null
                    || guardianRelationship.getGuardian().getDeletedAt() != null
                    || !"ACTIVE".equals(guardianRelationship.getGuardian().getStatus())
                    || !athleteId.equals(guardianRelationship.getAthlete().getUserId())
                    || !actorId.equals(guardianRelationship.getGuardian().getId())
                    || !((athleteId.equals(guardianRelationship.getRequestedBy().getId())
                            && actorId.equals(guardianRelationship.getAcceptedBy().getId()))
                        || (actorId.equals(guardianRelationship.getRequestedBy().getId())
                            && athleteId.equals(guardianRelationship.getAcceptedBy().getId())))) {
                throw new ForbiddenException("The authenticated user is not a verified guardian of this athlete");
            }
        } else {
            if (!athleteId.equals(actorId)) {
                throw new ForbiddenException("Only the athlete may provide consent once they are 18 or older");
            }
            if (guardianRelationshipId != null) {
                throw new BadRequestException("Adult athletes must not submit a guardianRelationshipId");
            }
        }

        ConsentRecord event = ConsentRecord.builder()
                .subject(athlete)
                .consentType(consentType)
                .trainer(trainer)
                .policyVersion(policyVersion.trim())
                .status(status)
                .eventBy(actor)
                .guardianRelationship(guardianRelationship)
                .source("MOBILE_APP")
                .evidenceReference(evidenceReference)
                .occurredAt(OffsetDateTime.now())
                .build();
        consentRepository.persist(event);

        var activeAssignment = trainerAssignments.findActiveAssignment(trainerId, athleteId);
        if ("GRANTED".equals(status) && activeAssignment == null) {
            AthleteProfile athleteProfile = athleteRepository.findById(athleteId);
            if (athleteProfile == null || !"ACTIVE".equals(athleteProfile.getStatus()))
                throw new NotFoundException("Active athlete profile not found");
            trainerAssignments.persist(TrainerAthleteAssignment.builder()
                    .trainer(trainer)
                    .athlete(athleteProfile)
                    .status("ACTIVE")
                    .startsAt(OffsetDateTime.now())
                    .assignedBy(actor)
                    .notes("Formal trainer-athlete relationship created after accepted program interest and explicit data consent")
                    .build());
        } else if (!"GRANTED".equals(status) && activeAssignment != null) {
            activeAssignment.setStatus("REVOKED");
            activeAssignment.setEndsAt(OffsetDateTime.now());
        }

        if ("GRANTED".equals(status)) {
            notificationService.sendTrainerDataAccessConsentNotification(
                    trainerId, athleteId, athlete.getDisplayName(), true);
        } else if ("REVOKED".equals(status)) {
            notificationService.sendTrainerDataAccessConsentNotification(
                    trainerId, athleteId, athlete.getDisplayName(), false);
        }
        return event;
    }

    @Transactional
    public List<GuardianRelationship> relationshipsForGuardian(UUID guardianId) {
        return guardianRepository.findByGuardianId(guardianId);
    }

    @Transactional
    public List<GuardianRelationship> relationshipsForAthlete(UUID athleteId, UUID actorId, boolean admin) {
        if (athleteId == null || actorId == null) throw new BadRequestException("Athlete and actor are required");
        if (!admin && !athleteId.equals(actorId)) requireVerifiedGuardian(athleteId, actorId);
        return guardianRepository.findByAthleteId(athleteId);
    }

    @Transactional
    public List<GuardianRelationship> pendingRelationships() {
        return guardianRepository.findPending();
    }

    @Transactional
    public void requireVerifiedGuardian(UUID athleteId, UUID guardianId) {
        if (athleteId == null || guardianId == null) throw new ForbiddenException("A verified guardian relationship is required");
        User athlete = userRepository.findById(athleteId);
        if (athlete == null || athlete.getDeletedAt() != null || !"ACTIVE".equals(athlete.getStatus())
                || !isMinorAthlete(athlete) || !guardianRepository.hasVerifiedRelationship(athleteId, guardianId))
            throw new ForbiddenException("A verified guardian relationship for an athlete under 18 is required");
    }

    public List<ConsentRecord> history(UUID athleteId, UUID actorId, boolean admin, String consentType, UUID trainerId) {
        requireConsentReadAccess(athleteId, actorId, admin);
        if (consentType == null || !CONSENT_TYPES.contains(consentType))
            throw new BadRequestException("Unsupported consentType");
        if (trainerId == null) throw new BadRequestException("trainerId is required");
        return consentRepository.findHistoryForTrainer(athleteId, consentType, trainerId);
    }

    public ConsentRecord current(UUID athleteId, UUID actorId, boolean admin, String consentType, UUID trainerId) {
        requireConsentReadAccess(athleteId, actorId, admin);
        if (consentType == null || !CONSENT_TYPES.contains(consentType))
            throw new BadRequestException("Unsupported consentType");
        if (trainerId == null) throw new BadRequestException("trainerId is required");
        return consentRepository.findLatestForTrainer(athleteId, consentType, trainerId);
    }

    private boolean isMinorAthlete(User athlete) {
        if (!(athlete instanceof Player player) || player.getBirthDate() == null) {
            throw new BadRequestException("A valid athlete birth date is required to determine guardian consent authority");
        }
        if (player.getBirthDate().isAfter(LocalDate.now())) {
            throw new BadRequestException("Athlete birth date cannot be in the future");
        }
        return player.getBirthDate().isAfter(LocalDate.now().minusYears(18));
    }

    private void requireConsentReadAccess(UUID athleteId, UUID actorId, boolean admin) {
        if (athleteId == null || actorId == null) throw new BadRequestException("Athlete and authenticated actor are required");
        if (admin || athleteId.equals(actorId)) return;
        requireVerifiedGuardian(athleteId, actorId);
    }
}