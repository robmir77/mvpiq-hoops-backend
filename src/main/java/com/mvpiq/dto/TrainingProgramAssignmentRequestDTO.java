package com.mvpiq.dto;

import lombok.Data;

import java.time.OffsetDateTime;
import java.util.UUID;

@Data
public class TrainingProgramAssignmentRequestDTO {
    private UUID athleteId;
    private OffsetDateTime startsAt;
    private OffsetDateTime targetEndAt;
    private String notes;
}
