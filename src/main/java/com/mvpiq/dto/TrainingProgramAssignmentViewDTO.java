package com.mvpiq.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.OffsetDateTime;
import java.util.UUID;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TrainingProgramAssignmentViewDTO {
    private UUID id;
    private String status;
    private OffsetDateTime startsAt;
    private OffsetDateTime targetEndAt;
    private OffsetDateTime completedAt;
    private String notes;
    private OffsetDateTime createdAt;
    private UUID trainerId;
    private String trainerDisplayName;
    private UUID athleteId;
    private String athleteDisplayName;
    private TrainingProgramViewDTO program;
}
