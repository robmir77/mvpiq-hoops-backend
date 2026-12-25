package com.mvpiq.dto;

import com.mvpiq.model.GuardianRelationship;
import java.time.OffsetDateTime;
import java.util.UUID;

public record GuardianRelationshipDTO(
        UUID id,
        UUID athleteId,
        UUID guardianId,
        String relationshipType,
        String status,
        UUID requestedBy,
        UUID acceptedBy,
        OffsetDateTime acceptedAt,
        UUID verifiedBy,
        String athleteDisplayName,
        String guardianDisplayName,
        OffsetDateTime verifiedAt,
        boolean verificationReferencePresent,
        UUID rejectedBy,
        OffsetDateTime rejectedAt,
        String rejectionReason,
        OffsetDateTime createdAt) {
    public static GuardianRelationshipDTO from(GuardianRelationship value) {
        return new GuardianRelationshipDTO(
                value.getId(),
                value.getAthlete() == null ? null : value.getAthlete().getUserId(),
                value.getGuardian() == null ? null : value.getGuardian().getId(),
                value.getRelationshipType(),
                value.getStatus(),
                value.getRequestedBy() == null ? null : value.getRequestedBy().getId(),
                value.getAcceptedBy() == null ? null : value.getAcceptedBy().getId(),
                value.getAcceptedAt(),
                value.getVerifiedBy() == null ? null : value.getVerifiedBy().getId(),
                value.getAthlete() == null || value.getAthlete().getUser() == null ? null : value.getAthlete().getUser().getDisplayName(),
                value.getGuardian() == null ? null : value.getGuardian().getDisplayName(),
                value.getVerifiedAt(),
                value.getVerificationReference() != null && !value.getVerificationReference().isBlank(),
                value.getRejectedBy() == null ? null : value.getRejectedBy().getId(),
                value.getRejectedAt(),
                value.getRejectionReason(),
                value.getCreatedAt());
    }
}