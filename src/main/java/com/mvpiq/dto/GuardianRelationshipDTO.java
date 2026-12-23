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
        UUID verifiedBy,
        OffsetDateTime verifiedAt,
        OffsetDateTime createdAt) {
    public static GuardianRelationshipDTO from(GuardianRelationship value) {
        return new GuardianRelationshipDTO(
                value.getId(),
                value.getAthlete() == null ? null : value.getAthlete().getUserId(),
                value.getGuardian() == null ? null : value.getGuardian().getId(),
                value.getRelationshipType(),
                value.getStatus(),
                value.getRequestedBy() == null ? null : value.getRequestedBy().getId(),
                value.getVerifiedBy() == null ? null : value.getVerifiedBy().getId(),
                value.getVerifiedAt(),
                value.getCreatedAt());
    }
}