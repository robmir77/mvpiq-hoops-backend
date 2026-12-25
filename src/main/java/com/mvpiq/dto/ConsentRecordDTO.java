package com.mvpiq.dto;

import com.mvpiq.model.ConsentRecord;
import java.time.OffsetDateTime;
import java.util.UUID;

public record ConsentRecordDTO(
        UUID id,
        UUID subjectUserId,
        String consentType,
        UUID trainerUserId,
        String policyVersion,
        String status,
        UUID eventBy,
        UUID guardianRelationshipId,
        String source,
        OffsetDateTime occurredAt) {
    public static ConsentRecordDTO from(ConsentRecord value) {
        return new ConsentRecordDTO(
                value.getId(),
                value.getSubject() == null ? null : value.getSubject().getId(),
                value.getConsentType(),
                value.getTrainer() == null ? null : value.getTrainer().getId(),
                value.getPolicyVersion(),
                value.getStatus(),
                value.getEventBy() == null ? null : value.getEventBy().getId(),
                value.getGuardianRelationship() == null ? null : value.getGuardianRelationship().getId(),
                value.getSource(),
                value.getOccurredAt());
    }
}
