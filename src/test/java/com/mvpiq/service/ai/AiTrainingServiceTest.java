package com.mvpiq.service.ai;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.mvpiq.client.GroqClient;
import com.mvpiq.dto.ai.GroqChatCompletionRequestDTO;
import com.mvpiq.dto.ai.GroqChatCompletionResponseDTO;
import com.mvpiq.dto.ai.TrainingGenerationRequestDTO;
import com.mvpiq.dto.ai.TrainingProgramDTO;
import com.mvpiq.model.Exercise;
import com.mvpiq.model.Player;
import com.mvpiq.repositories.AthleteGoalsRepository;
import com.mvpiq.repositories.ExerciseRepository;
import com.mvpiq.repositories.PlayerRepository;
import com.mvpiq.repositories.TrainingProgramRepository;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class AiTrainingServiceTest {
    @Test
    void replacesAnInvalidAiExerciseWithARealPublicCatalogFallback() {
        UUID playerId = UUID.randomUUID();
        Player player = new Player();
        player.setId(playerId);

        Exercise publicExercise = Exercise.builder()
                .id(UUID.randomUUID())
                .title("Tiro piazzato")
                .category("tiro")
                .description("Tiro da posizione ravvicinata")
                .build();

        GroqClient groq = mock(GroqClient.class);
        AiPromptBuilderService promptBuilder = mock(AiPromptBuilderService.class);
        PlayerRepository players = mock(PlayerRepository.class);
        AthleteGoalsRepository goals = mock(AthleteGoalsRepository.class);
        TrainingProgramRepository programs = mock(TrainingProgramRepository.class);
        doAnswer(invocation -> {
            com.mvpiq.model.TrainingProgram persisted = invocation.getArgument(0);
            if (persisted.getId() == null) persisted.setId(UUID.randomUUID());
            return null;
        }).when(programs).persist(any(com.mvpiq.model.TrainingProgram.class));
        ExerciseRepository exercises = mock(ExerciseRepository.class);

        when(players.findByIdOptional(playerId)).thenReturn(Optional.of(player));
        when(goals.findByPlayerId(playerId)).thenReturn(List.of());
        when(promptBuilder.buildPrompt(any(), eq(player), isNull(), anyList())).thenReturn("prompt");
        String invalidProgramJson = String.format(
                "{\"title\":\"Test\",\"weeks\":[{\"week\":1,\"progressionNote\":\"Tecnica\",\"days\":[{\"day\":1,\"title\":\"Sessione\",\"exercises\":[{\"exerciseId\":\"%s\",\"name\":\"Tiro piazzato\",\"durationMinutes\":20}]}]}]}",
                publicExercise.getId());
        GroqChatCompletionResponseDTO groqResponse = GroqChatCompletionResponseDTO.builder()
                .choices(List.of(GroqChatCompletionResponseDTO.Choice.builder()
                        .message(GroqChatCompletionResponseDTO.Message.builder()
                                .content(invalidProgramJson)
                                .build())
                        .build()))
                .build();
        when(groq.createChatCompletion(eq("Bearer test-key"), any())).thenReturn(groqResponse);
        when(exercises.findPublicExercises()).thenReturn(List.of(publicExercise));

        AiTrainingService service = new AiTrainingService();
        service.calendarService = mock(AiTrainingCalendarService.class);
        service.groqClient = groq;
        service.groqApiKey = "test-key";
        service.groqModel = "openai/gpt-oss-120b";
        service.promptBuilderService = promptBuilder;
        service.playerRepository = players;
        service.athleteGoalsRepository = goals;
        service.trainingProgramRepository = programs;
        service.exerciseRepository = exercises;
        ObjectMapper mapper = new ObjectMapper();
        service.objectMapper = mapper;

        TrainingGenerationRequestDTO request = TrainingGenerationRequestDTO.builder()
                .athleteId(playerId)
                .goal("Migliorare il tiro")
                .skillFocus("SHOOTING")
                .skillLevel("INTERMEDIATE")
                .sessionsPerWeek(1)
                .trainingDaysOfWeek(List.of(1))
                .preferredTrainingTime("18:30")
                .timeZoneId("Europe/Rome")
                .sessionDurationMinutes(60)
                .weeks(1)
                .build();

        var result = service.generateTrainingProgram(request);

        assertEquals("FALLBACK", result.getAiModel());
        ArgumentCaptor<GroqChatCompletionRequestDTO> requestCaptor =
                ArgumentCaptor.forClass(GroqChatCompletionRequestDTO.class);
        verify(groq).createChatCompletion(eq("Bearer test-key"), requestCaptor.capture());
        assertEquals("openai/gpt-oss-120b", requestCaptor.getValue().getModel());
        assertEquals("json_schema", requestCaptor.getValue().getResponseFormat().get("type"));
        assertEquals(Boolean.FALSE, requestCaptor.getValue().getIncludeReasoning());
        assertEquals(1, requestCaptor.getValue().getMessages().size());
        assertTrue(result.getAiPrompt().contains("failed validation"));
        JsonNode generationParameters = result.getAiGenerationParameters();
        assertTrue(generationParameters != null && generationParameters.isObject());
        assertEquals("Migliorare il tiro", generationParameters.path("goal").asText());
        JsonNode programJson = result.getProgramJson();
        assertTrue(programJson != null && programJson.isObject());
        TrainingProgramDTO program = mapper.convertValue(programJson, TrainingProgramDTO.class);
        assertEquals(publicExercise.getId().toString(),
                program.getWeeks().get(0).getDays().get(0).getExercises().get(0).getExerciseId());
        assertEquals("Tiro piazzato",
                program.getWeeks().get(0).getDays().get(0).getExercises().get(0).getName());
        assertEquals(2, program.getWeeks().get(0).getDays().get(0).getExercises().get(0).getSets());
        assertEquals(8, program.getWeeks().get(0).getDays().get(0).getExercises().get(0).getRepetitions());
        assertTrue(program.getWeeks().get(0).getProgressionNote().contains("tecnica"));
    }
}
