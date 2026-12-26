package com.mvpiq.service.ai;

import com.mvpiq.dto.ai.TrainingGenerationRequestDTO;
import com.mvpiq.model.Exercise;
import com.mvpiq.model.Player;
import com.mvpiq.model.PositionMetadata;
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
                .category("SHOOTING")
                .difficulty("BEGINNER")
                .durationSeconds(60)
                .instructions("Mantieni equilibrio")
                .build();
        Exercise unrelatedExercise = Exercise.builder()
                .id(UUID.randomUUID())
                .title("Footwork Drill")
                .category("footwork")
                .build();
        when(exercises.findPublicExercises()).thenReturn(List.of(publicExercise, unrelatedExercise));

        AiPromptBuilderService service = new AiPromptBuilderService();
        service.exerciseRepository = exercises;
        TrainingGenerationRequestDTO request = TrainingGenerationRequestDTO.builder()
                .goal("Migliorare il tiro")
                .skillFocus("SHOOTING")
                .skillLevel("INTERMEDIATE")
                .sessionsPerWeek(3)
                .trainingDaysOfWeek(List.of(1, 3, 5))
                .preferredTrainingTime("18:30")
                .timeZoneId("Europe/Rome")
                .sessionDurationMinutes(60)
                .weeks(4)
                .build();

        Player player = new Player();
        player.setApproximateAge(22);
        player.setHeightCm(Short.valueOf((short) 190));
        player.setWeightKg(Short.valueOf((short) 85));
        player.setDominantHand("RIGHT");
        player.setWingspanCm(Short.valueOf((short) 195));
        player.setVerticalJumpCm(Short.valueOf((short) 70));
        player.setPreferredPosition(PositionMetadata.builder().code("SG").label("Guardia").build());

        String prompt = service.buildPrompt(request, player, null);

        assertTrue(prompt.contains("Primary skill focus: SHOOTING"));
        assertTrue(prompt.contains("Preferred training days (ISO weekdays, Monday=1, Sunday=7): [1, 3, 5]"));
        assertTrue(prompt.contains("Preferred local training time: 18:30"));
        assertTrue(prompt.contains("Time zone: Europe/Rome"));
        assertTrue(prompt.contains("repeatable shooting mechanics"));
        assertTrue(prompt.contains("Progress repetitions and range gradually"));
        assertTrue(prompt.contains("progressionNote"));
        assertTrue(prompt.contains("integer sets (1-8)"));
        assertTrue(prompt.contains("\\\"sets\\\": 3"));
        assertTrue(prompt.contains("directly train this skill"));
        assertTrue(prompt.contains("Tiro piazzato"));
        assertTrue(!prompt.contains("Footwork Drill"));
        assertTrue(prompt.contains(publicExercise.getId().toString()));
        assertTrue(prompt.contains("Category: SHOOTING"));
        assertTrue(prompt.contains("Difficulty: BEGINNER"));
        assertTrue(prompt.contains("Instructions: Mantieni equilibrio"));
        assertTrue(prompt.contains("Age: 22"));
        assertTrue(prompt.contains("Weight: 85kg"));
        assertTrue(prompt.contains("Dominant hand: RIGHT"));
        assertTrue(prompt.contains("Wingspan: 195cm"));
        assertTrue(prompt.contains("Vertical jump: 70cm"));
        assertTrue(prompt.contains("SG - Guardia"));
        assertTrue(prompt.contains("coaching notes in Italian"));
        assertTrue(prompt.contains("never invent or modify an exercise ID"));
        verify(exercises).findPublicExercises();
        verifyNoMoreInteractions(exercises);
    }
}
