package com.mvpiq.service.ai;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.mvpiq.client.GroqClient;
import com.mvpiq.dto.ai.GroqChatCompletionRequestDTO;
import com.mvpiq.dto.ai.GroqChatCompletionResponseDTO;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import com.mvpiq.dto.ai.TrainingGenerationRequestDTO;
import com.mvpiq.dto.ai.TrainingProgramDTO;
import com.mvpiq.enums.GenerationStatus;
import com.mvpiq.enums.SourceType;
import com.mvpiq.model.AthleteGoal;
import com.mvpiq.model.Player;
import com.mvpiq.model.Exercise;
import com.mvpiq.model.TrainingProgram;
import com.mvpiq.repositories.AthleteGoalsRepository;
import com.mvpiq.repositories.ExerciseRepository;
import com.mvpiq.repositories.PlayerRepository;
import com.mvpiq.repositories.TrainingProgramRepository;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import lombok.extern.slf4j.Slf4j;
import org.eclipse.microprofile.rest.client.inject.RestClient;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.Collections;

@ApplicationScoped
@Slf4j
public class AiTrainingService {
    
    @Inject
    @RestClient
    GroqClient groqClient;

    @ConfigProperty(name = "groq.api.key", defaultValue = "__DISABLED__")
    String groqApiKey;

    @ConfigProperty(name = "groq.model", defaultValue = "openai/gpt-oss-120b")
    String groqModel;
    
    @Inject
    AiPromptBuilderService promptBuilderService;
    
    @Inject
    PlayerRepository playerRepository;
    
    @Inject
    AthleteGoalsRepository athleteGoalsRepository;
    
    @Inject
    TrainingProgramRepository trainingProgramRepository;

    @Inject
    ExerciseRepository exerciseRepository;

    @Inject
    AiTrainingCalendarService calendarService;
    
    @Inject
    ObjectMapper objectMapper;
    
    @Transactional
    public TrainingProgram generateTrainingProgram(TrainingGenerationRequestDTO request) {
        try {
            // Retrieve athlete profile
            Player athlete = playerRepository.findByIdOptional(request.getAthleteId())
                    .orElseThrow(() -> new RuntimeException("Athlete not found"));
            
            // Retrieve goal if specified
            AthleteGoal goal = null;
            if (request.getGoal() != null && !request.getGoal().trim().isEmpty()) {
                goal = athleteGoalsRepository.findByPlayerId(request.getAthleteId())
                        .stream()
                        .filter(g -> g.getTitle().equalsIgnoreCase(request.getGoal()))
                        .findFirst()
                        .orElse(null);
            }
            
            // Build an adaptive prompt from this athlete's recent completed sessions only.
            List<com.mvpiq.model.AiTrainingScheduledSession> recentSessions = calendarService.recentCompletedForAthlete(request.getAthleteId());
            String prompt = promptBuilderService.buildPrompt(request, athlete, goal,
                    recentSessions == null ? List.of() : recentSessions);
            
            // Create training program record with PENDING status
            TrainingProgram program = TrainingProgram.builder()
                    .owner(athlete)
                    .title("AI Generated: " + (request.getGoal() != null ? request.getGoal() : "Custom Training"))
                    .description("AI-generated training program")
                    .sourceType(SourceType.AI_GENERATED)
                    .goal(goal)
                    .generatedByAi(true)
                    .aiModel(groqModel)
                    .aiPrompt(prompt)
                    .aiGenerationParameters(toJsonObject(request))
                    .generationStatus(GenerationStatus.PENDING)
                    .isPublic(false)
                    .isActive(false)
                    .build();
            
            trainingProgramRepository.persist(program);
            
            try {
                // Update status to GENERATING
                program.setGenerationStatus(GenerationStatus.GENERATING);
                trainingProgramRepository.persist(program);
                
                // Generate a schema-constrained JSON response through Groq.
                log.info("AI training generation: calling Groq programId={} model={} weeks={} sessionsPerWeek={} skillFocus={}",
                        program.getId(), groqModel, request.getWeeks(), request.getSessionsPerWeek(), request.getSkillFocus());
                String aiContent = generateWithGroq(prompt, 0.7);
                log.info("AI training generation: Groq response received programId={} contentLength={}",
                        program.getId(), aiContent.length());
                TrainingProgramDTO parsedProgram = parseAiResponse(aiContent);
                log.info("AI training generation: response parsed programId={} weeks={}",
                        program.getId(), parsedProgram.getWeeks() == null ? 0 : parsedProgram.getWeeks().size());
                TrainingProgramDTO aiProgram = validateGeneratedProgram(parsedProgram, request);
                log.info("AI training generation: response validated programId={}", program.getId());

                program.setProgramJson(toJsonObject(aiProgram));
                program.setGenerationStatus(GenerationStatus.COMPLETED);
                program.setGeneratedAt(OffsetDateTime.now());
                
            } catch (Exception e) {
                log.error("AI training generation failed programId={} exceptionType={} message={}",
                        program.getId(), e.getClass().getName(), e.getMessage(), e);
                
                if (isFallbackEligible(e)) {
                    log.warn("AI generation unavailable or returned an invalid plan; using the public exercise catalog fallback");
                    TrainingProgramDTO fallbackProgram = generateFallbackProgram(request);
                    program.setProgramJson(toJsonObject(fallbackProgram));
                    program.setGenerationStatus(GenerationStatus.COMPLETED);
                    program.setGeneratedAt(OffsetDateTime.now());
                    program.setAiModel("FALLBACK");
                    program.setAiPrompt("Fallback program - AI unavailable or response failed validation");
                    activateProgram(program);
                    calendarService.materialize(program);
                    return program;
                }
                
                program.setGenerationStatus(GenerationStatus.FAILED);
                throw new RuntimeException("Failed to generate training program: " + e.getMessage(), e);
            }
            
            trainingProgramRepository.persist(program);
            if (program.getGenerationStatus() == GenerationStatus.COMPLETED) {
                activateProgram(program);
                calendarService.materialize(program);
            }
            return program;
            
        } catch (Exception e) {
            log.error("Error in generateTrainingProgram", e);
            throw new RuntimeException("Failed to generate training program", e);
        }
    }
    
    private String generateWithGroq(String prompt, double temperature) {
        if (groqApiKey == null || groqApiKey.isBlank() || "__DISABLED__".equals(groqApiKey)) {
            throw new IllegalStateException("GROQ_API_KEY is not configured");
        }

        GroqChatCompletionRequestDTO request = GroqChatCompletionRequestDTO.builder()
                .model(groqModel)
                .messages(List.of(
                        GroqChatCompletionRequestDTO.Message.builder()
                                .role("user")
                                .content(prompt)
                                .build()))
                .temperature(temperature)
                .maxCompletionTokens(4000)
                .reasoningEffort("low")
                .includeReasoning(false)
                .responseFormat(Map.of(
                        "type", "json_schema",
                        "json_schema", Map.of(
                                "name", "training_program",
                                "strict", true,
                                "schema", trainingProgramSchema())))
                .build();

        log.info("Groq chat completion request: model={} promptLength={} temperature={} responseFormat=json_schema",
                groqModel, prompt.length(), temperature);
        final GroqChatCompletionResponseDTO response;
        try {
            response = groqClient.createChatCompletion("Bearer " + groqApiKey, request);
        } catch (jakarta.ws.rs.WebApplicationException e) {
            int status = e.getResponse() == null ? -1 : e.getResponse().getStatus();
            log.error("Groq API returned HTTP error: model={} status={}", groqModel, status, e);
            throw e;
        } catch (Exception e) {
            log.error("Groq API call failed before a valid response: model={} exceptionType={}",
                    groqModel, e.getClass().getName(), e);
            throw e;
        }
        if (response == null || response.getChoices() == null || response.getChoices().isEmpty()
                || response.getChoices().get(0).getMessage() == null
                || response.getChoices().get(0).getMessage().getContent() == null
                || response.getChoices().get(0).getMessage().getContent().isBlank()) {
            throw new IllegalStateException("Groq returned an empty AI response");
        }
        String content = response.getChoices().get(0).getMessage().getContent();
        log.info("Groq API response metadata: model={} finishReason={} contentLength={}",
                groqModel, response.getChoices().get(0).getFinish_reason(), content.length());
        return content;
    }

    private Map<String, Object> trainingProgramSchema() {
        Map<String, Object> exercise = Map.of(
                "type", "object",
                "additionalProperties", false,
                "properties", Map.of(
                        "exerciseId", Map.of("type", "string"),
                        "name", Map.of("type", "string"),
                        "durationMinutes", Map.of("type", "integer"),
                        "sets", Map.of("type", "integer"),
                        "repetitions", Map.of("type", "integer"),
                        "notes", Map.of("type", "string")),
                "required", List.of("exerciseId", "name", "durationMinutes", "sets", "repetitions", "notes"));

        Map<String, Object> day = Map.of(
                "type", "object",
                "additionalProperties", false,
                "properties", Map.of(
                        "day", Map.of("type", "integer"),
                        "title", Map.of("type", "string"),
                        "exercises", Map.of("type", "array", "items", exercise)),
                "required", List.of("day", "title", "exercises"));

        Map<String, Object> week = Map.of(
                "type", "object",
                "additionalProperties", false,
                "properties", Map.of(
                        "week", Map.of("type", "integer"),
                        "progressionNote", Map.of("type", "string"),
                        "days", Map.of("type", "array", "items", day)),
                "required", List.of("week", "progressionNote", "days"));

        return Map.of(
                "type", "object",
                "additionalProperties", false,
                "properties", Map.of(
                        "title", Map.of("type", "string"),
                        "weeks", Map.of("type", "array", "items", week)),
                "required", List.of("title", "weeks"));
    }

    /** Convert DTOs to plain JSON maps before binding them to Hibernate JSON columns. */
    private JsonNode toJsonObject(Object value) {
        return objectMapper.valueToTree(value);
    }

    private boolean isFallbackEligible(Exception exception) {
        for (Throwable cause = exception; cause != null; cause = cause.getCause()) {
            if (cause instanceof JsonProcessingException || cause instanceof IllegalArgumentException) return true;
            String message = cause.getMessage();
            if (message == null) continue;
            String normalized = message.toLowerCase();
            if (normalized.contains("connection") || normalized.contains("network")
                    || normalized.contains("refused") || normalized.contains("timeout")
                    || normalized.contains("no valid json") || normalized.contains("invalid ai response")
                    || normalized.contains("not configured") || normalized.contains("unauthorized")
                    || normalized.contains("rate limit") || normalized.contains("too many requests")
                    || normalized.contains("http 429") || normalized.contains("http 401")
                    || normalized.contains("http 400") || normalized.contains("http 403")
                    || normalized.contains("forbidden")
                    || normalized.contains("http 502") || normalized.contains("http 503")) {
                return true;
            }
        }
        return false;
    }

    private TrainingProgramDTO validateGeneratedProgram(TrainingProgramDTO generated, TrainingGenerationRequestDTO request) {
        if (generated == null || generated.getWeeks() == null || generated.getWeeks().size() != request.getWeeks()) {
            throw new IllegalArgumentException("AI program does not contain the requested number of weeks");
        }

        Map<String, Exercise> publicCatalog = new HashMap<>();
        for (Exercise exercise : exerciseRepository.findPublicExercises()) {
            if (AiSkillFocus.matches(request.getSkillFocus(), exercise)) {
                publicCatalog.put(exercise.getId().toString(), exercise);
            }
        }
        if (publicCatalog.isEmpty()) {
            throw new IllegalArgumentException("No public exercises are available for the selected basketball skill");
        }

        for (int weekIndex = 0; weekIndex < generated.getWeeks().size(); weekIndex++) {
            TrainingProgramDTO.TrainingWeekDTO week = generated.getWeeks().get(weekIndex);
            if (week == null || week.getWeek() == null || week.getWeek() != weekIndex + 1
                    || week.getProgressionNote() == null || week.getProgressionNote().isBlank()
                    || week.getDays() == null || week.getDays().size() != request.getSessionsPerWeek()) {
                throw new IllegalArgumentException("AI week does not contain the requested number of sessions");
            }
            for (int dayIndex = 0; dayIndex < week.getDays().size(); dayIndex++) {
                TrainingProgramDTO.TrainingDayDTO day = week.getDays().get(dayIndex);
                if (day == null || day.getDay() == null || day.getDay() != dayIndex + 1
                        || day.getExercises() == null || day.getExercises().isEmpty()) {
                    throw new IllegalArgumentException("AI session contains no exercises");
                }
                int totalDuration = 0;
                for (TrainingProgramDTO.TrainingExerciseDTO item : day.getExercises()) {
                    if (item == null) throw new IllegalArgumentException("AI session contains an invalid exercise");
                    Exercise catalogExercise = publicCatalog.get(item.getExerciseId());
                    if (catalogExercise == null) {
                        throw new IllegalArgumentException("AI selected an exercise outside the public catalog");
                    }
                    if (item.getDurationMinutes() == null || item.getDurationMinutes() <= 0
                            || item.getSets() == null || item.getSets() < 1 || item.getSets() > 8
                            || item.getRepetitions() == null || item.getRepetitions() < 1 || item.getRepetitions() > 100) {
                        throw new IllegalArgumentException("AI exercise must include safe positive duration, sets and repetitions");
                    }
                    totalDuration += item.getDurationMinutes();
                    item.setName(catalogExercise.getTitle());
                }
                if (totalDuration > request.getSessionDurationMinutes()) {
                    throw new IllegalArgumentException("AI session exceeds the requested duration");
                }
            }
        }
        return generated;
    }

    private TrainingProgramDTO parseAiResponse(String aiResponse) {
        try {
            // Extract JSON from response (in case there's extra text)
            String jsonContent = extractJsonFromResponse(aiResponse);
            return objectMapper.readValue(jsonContent, TrainingProgramDTO.class);
        } catch (JsonProcessingException e) {
            log.error("Failed to parse Groq response as JSON; responseLength={}",
                    aiResponse == null ? 0 : aiResponse.length(), e);
            throw new RuntimeException("Invalid AI response format", e);
        }
    }
    
    private String extractJsonFromResponse(String response) {
        // Look for JSON object boundaries
        int start = response.indexOf("{");
        int end = response.lastIndexOf("}");
        
        if (start != -1 && end != -1 && end > start) {
            return response.substring(start, end + 1);
        }
        
        throw new RuntimeException("No valid JSON found in AI response");
    }
    
    public boolean hasPublicExercisesForSkillFocus(String skillFocus) {
        return exerciseRepository.findPublicExercises().stream()
                .anyMatch(exercise -> AiSkillFocus.matches(skillFocus, exercise));
    }

    public List<TrainingProgram> getAthletePrograms(UUID athleteId) {
        return trainingProgramRepository.findByOwnerId(athleteId);
    }
    
    public TrainingProgram getProgramById(UUID programId) {
        return trainingProgramRepository.findById(programId);
    }
    
    private TrainingProgramDTO generateFallbackProgram(TrainingGenerationRequestDTO request) {
        List<Exercise> publicExercises = exerciseRepository.findPublicExercises().stream()
                .filter(exercise -> AiSkillFocus.matches(request.getSkillFocus(), exercise))
                .toList();
        if (publicExercises.isEmpty()) {
            throw new IllegalStateException("No public exercises are available for a safe fallback program for the selected skill");
        }

        int sessionDuration = request.getSessionDurationMinutes();
        int exerciseCount = Math.min(3, publicExercises.size());
        List<TrainingProgramDTO.TrainingWeekDTO> weeks = new ArrayList<>();

        for (int week = 1; week <= request.getWeeks(); week++) {
            List<TrainingProgramDTO.TrainingDayDTO> days = new ArrayList<>();
            for (int day = 1; day <= request.getSessionsPerWeek(); day++) {
                List<TrainingProgramDTO.TrainingExerciseDTO> exercises = new ArrayList<>();
                int baseDuration = sessionDuration / exerciseCount;
                int remainder = sessionDuration % exerciseCount;

                for (int index = 0; index < exerciseCount; index++) {
                    int catalogIndex = Math.floorMod((week - 1) * request.getSessionsPerWeek() + day - 1 + index, publicExercises.size());
                    Exercise exercise = publicExercises.get(catalogIndex);
                    exercises.add(TrainingProgramDTO.TrainingExerciseDTO.builder()
                            .exerciseId(exercise.getId().toString())
                            .name(exercise.getTitle())
                            .durationMinutes(baseDuration + (index < remainder ? 1 : 0))
                            .sets(Math.min(4, 2 + (week - 1) / 3))
                            .repetitions(Math.min(20, 8 + (week - 1) * 2))
                            .notes(exercise.getInstructions() != null ? exercise.getInstructions() : exercise.getDescription())
                            .build());
                }

                days.add(TrainingProgramDTO.TrainingDayDTO.builder()
                        .day(day)
                        .title(String.format("Giorno %d - Sessione tecnica", day))
                        .exercises(exercises)
                        .build());
            }
            String progressionNote = week == 1
                    ? "Consolidamento della tecnica e rilevazione del livello iniziale."
                    : week == request.getWeeks()
                        ? "Consolidamento della qualità esecutiva e verifica dei progressi senza aumenti forzati."
                        : "Progressione graduale del volume mantenendo controllo tecnico e recupero.";
            weeks.add(TrainingProgramDTO.TrainingWeekDTO.builder()
                    .week(week)
                    .progressionNote(progressionNote)
                    .days(days)
                    .build());
        }

        return TrainingProgramDTO.builder()
                .title("Programma tecnico - " + request.getGoal())
                .weeks(weeks)
                .build();
    }

    private void activateProgram(TrainingProgram program) {
        if (program == null || program.getId() == null || program.getOwner() == null
                || program.getOwner().getId() == null) {
            throw new IllegalStateException("A generated training program must have an owner and identifier");
        }
        trainingProgramRepository.deactivateOtherActiveAiPrograms(program.getOwner().getId(), program.getId());
        program.setIsActive(true);
        trainingProgramRepository.persist(program);
        calendarService.cancelPlannedSessionsForOtherPrograms(program.getOwner().getId(), program.getId());
    }

    @Transactional
    public TrainingProgram regenerateProgram(UUID programId) {
        TrainingProgram existingProgram = trainingProgramRepository.findByIdOptional(programId)
                .orElseThrow(() -> new RuntimeException("Program not found"));
        
        if (existingProgram.getAiPrompt() == null) {
            throw new RuntimeException("Cannot regenerate non-AI program");
        }
        
        // Create new program as adaptation of existing one
        TrainingProgram newProgram = TrainingProgram.builder()
                .owner(existingProgram.getOwner())
                .title("Regenerated: " + existingProgram.getTitle())
                .description("Regenerated AI training program")
                .sourceType(SourceType.AI_ADAPTED)
                .goal(existingProgram.getGoal())
                .generatedByAi(true)
                .aiModel(existingProgram.getAiModel())
                .aiPrompt(existingProgram.getAiPrompt())
                .aiGenerationParameters(existingProgram.getAiGenerationParameters())
                .parentProgram(existingProgram)
                .generationStatus(GenerationStatus.PENDING)
                .isPublic(false)
                .isActive(false)
                .build();
        
        trainingProgramRepository.persist(newProgram);
        
        try {
            newProgram.setGenerationStatus(GenerationStatus.GENERATING);
            trainingProgramRepository.persist(newProgram);
            
            // Rebuild the prompt with the athlete's latest completed workouts so adaptation
            // reflects actual execution feedback, not only the original request.
            TrainingGenerationRequestDTO request = objectMapper.convertValue(
                    existingProgram.getAiGenerationParameters(), TrainingGenerationRequestDTO.class);
            request.setAthleteId(existingProgram.getOwner().getId());
            Player athlete = playerRepository.findByIdOptional(request.getAthleteId())
                    .orElseThrow(() -> new IllegalStateException("Athlete profile not found for adaptation"));
            List<com.mvpiq.model.AiTrainingScheduledSession> recentSessions =
                    calendarService.recentCompletedForAthlete(request.getAthleteId());
            String adaptivePrompt = promptBuilderService.buildPrompt(request, athlete, existingProgram.getGoal(),
                    recentSessions == null ? List.of() : recentSessions);
            newProgram.setAiPrompt(adaptivePrompt);
            newProgram.setAiModel(groqModel);
            String aiContent = generateWithGroq(adaptivePrompt, 0.8);
            TrainingProgramDTO parsedProgram = parseAiResponse(aiContent);
            TrainingProgramDTO aiProgram = validateGeneratedProgram(parsedProgram, request);
            newProgram.setProgramJson(toJsonObject(aiProgram));
            newProgram.setGenerationStatus(GenerationStatus.COMPLETED);
            newProgram.setGeneratedAt(OffsetDateTime.now());
            
        } catch (Exception e) {
            log.error("Error regenerating training program", e);
            newProgram.setGenerationStatus(GenerationStatus.FAILED);
        }
        
        trainingProgramRepository.persist(newProgram);
        if (newProgram.getGenerationStatus() == GenerationStatus.COMPLETED) {
            activateProgram(newProgram);
            calendarService.materialize(newProgram);
        }
        return newProgram;
    }
}
