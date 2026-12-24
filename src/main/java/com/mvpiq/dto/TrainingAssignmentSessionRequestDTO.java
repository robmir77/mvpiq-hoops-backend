package com.mvpiq.dto;

import lombok.Data;
import java.time.OffsetDateTime;

@Data
public class TrainingAssignmentSessionRequestDTO {
    private Integer weekNumber;
    private Integer sessionNumber;
    private String title;
    private OffsetDateTime scheduledAt;
    private Integer plannedDurationMinutes;
    private Object exercises;
    private String trainerNotes;
}