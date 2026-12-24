package com.mvpiq.dto;

import lombok.Data;

import java.util.List;

/** Input contract for creating or editing a trainer-owned manual program. */
@Data
public class TrainingProgramUpsertDTO {
    private String title;
    private String description;
    private Object programJson;
    private Boolean isPublic;
    private Integer estimatedDurationMinutes;
    private String difficulty;
    private List<String> tags;
}
