package com.mvpiq.dto;

import lombok.Data;

@Data
public class TrainingAssignmentSessionCompletionDTO {
    private Integer actualDurationMinutes;
    private Short perceivedEffort;
    private String athleteNotes;
}