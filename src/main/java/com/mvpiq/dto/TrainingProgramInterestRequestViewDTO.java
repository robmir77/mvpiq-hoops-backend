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
public class TrainingProgramInterestRequestViewDTO {
    private UUID id;
    private UUID programId;
    private String programTitle;
    private UUID trainerId;
    private String trainerDisplayName;
    private UUID athleteId;
    private String athleteDisplayName;
    private String message;
    private String status;
    private OffsetDateTime createdAt;
    private OffsetDateTime respondedAt;
}
