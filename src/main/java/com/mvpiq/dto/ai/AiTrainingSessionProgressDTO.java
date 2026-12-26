package com.mvpiq.dto.ai;

import lombok.Data;
import java.util.List;

@Data
public class AiTrainingSessionProgressDTO {
    private List<String> completedExerciseIds;
}
