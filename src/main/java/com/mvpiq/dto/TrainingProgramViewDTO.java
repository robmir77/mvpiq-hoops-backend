package com.mvpiq.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Stable API projection for public and trainer-owned training programs.
 * Never serializes the owning User entity.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TrainingProgramViewDTO {
    private UUID id;
    private UUID ownerId;
    private String title;
    private String description;
    private Object programJson;
    private Boolean isPublic;
    private OffsetDateTime createdAt;
    private OffsetDateTime updatedAt;
    private Integer estimatedDurationMinutes;
    private String difficulty;
    private List<String> tags;
    private String sourceType;
    private Boolean generatedByAi;
    private String generationStatus;
    private OffsetDateTime publishedAt;
}
