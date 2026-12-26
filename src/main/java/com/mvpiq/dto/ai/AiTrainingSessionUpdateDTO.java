package com.mvpiq.dto.ai;

import lombok.Data;
import java.time.OffsetDateTime;

@Data
public class AiTrainingSessionUpdateDTO {
    private OffsetDateTime scheduledAt;
    private String timeZoneId;
    private Integer actualDurationMinutes;
    private Short perceivedEffort;
    private String athleteNotes;
}
