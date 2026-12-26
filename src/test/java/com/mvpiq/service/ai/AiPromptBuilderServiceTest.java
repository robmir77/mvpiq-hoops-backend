package com.mvpiq.service.ai;

import com.mvpiq.dto.ai.TrainingGenerationRequestDTO;
import com.mvpiq.model.Exercise;
import com.mvpiq.model.Player;
import com.mvpiq.repositories.ExerciseRepository;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.*;

class AiPromptBuilderServiceTest {
    @Test
    void includesOnlyExercisesReturnedByThePublicCatalog() {
        ExerciseRepository exercises = mock(ExerciseRepository.class);
        Exercise publicExercise = Exercise.builder()
                .id(UUID.randomUUID())
                .title("Tiro piazzato")
                .build();
        when(exercises.findPublicExercises()).thenReturn(List.of(publicExercise));

        AiPromptBuilderService service = new AiPromptBuilderService();
        service.exerciseRepository = exercises;
        TrainingGenerationRequestDTO request = TrainingGenerationRequestDTO.builder()
                .goal("Migliorare il tiro")
                .skillLevel("INTERMEDIATE")
                .sessionsPerWeek(3)
                .sessionDurationMinutes(60)
                .weeks(4)
                .build();

        String prompt = service.buildPrompt(request, new Player(), null);

        assertTrue(prompt.contains("Tiro piazzato"));
        assertTrue(prompt.contains(publicExercise.getId().toString()));
        verify(exercises).findPublicExercises();
        verifyNoMoreInteractions(exercises);
    }
}
