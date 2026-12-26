package com.mvpiq.service.ai;

import com.mvpiq.dto.ai.TrainingGenerationRequestDTO;
import com.mvpiq.model.Player;
import com.mvpiq.model.Exercise;
import com.mvpiq.model.AthleteGoal;
import com.mvpiq.repositories.ExerciseRepository;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import lombok.extern.slf4j.Slf4j;

import java.util.List;
import java.util.stream.Collectors;

@ApplicationScoped
@Slf4j
public class AiPromptBuilderService {
    
    @Inject
    ExerciseRepository exerciseRepository;
    
    private String formatExerciseForPrompt(Exercise exercise) {
        StringBuilder details = new StringBuilder(exercise.getTitle())
                .append(" (ID: ").append(exercise.getId()).append(")");
        if (exercise.getCategory() != null) details.append(" | Category: ").append(exercise.getCategory());
        if (exercise.getDifficulty() != null) details.append(" | Difficulty: ").append(exercise.getDifficulty());
        if (exercise.getDurationSeconds() != null) details.append(" | Suggested duration: ").append(exercise.getDurationSeconds()).append(" seconds");
        if (exercise.getEquipment() != null) details.append(" | Equipment: ").append(exercise.getEquipment());
        if (exercise.getDescription() != null) details.append(" | Description: ").append(exercise.getDescription());
        if (exercise.getInstructions() != null) details.append(" | Instructions: ").append(exercise.getInstructions());
        return details.toString();
    }

    public String buildPrompt(TrainingGenerationRequestDTO request, Player athlete, AthleteGoal goal) {
        // Recupera catalogo esercizi disponibili
        List<String> availableExercises = exerciseRepository.findPublicExercises()
                .stream()
                .map(this::formatExerciseForPrompt)
                .toList();
        
        StringBuilder prompt = new StringBuilder();
        prompt.append("Create a ").append(request.getWeeks()).append("-week basketball training program.\n");
        prompt.append("Write all session titles and coaching notes in Italian.\n\n");
        
        // Player Information
        prompt.append("Player Information:\n");
        if (athlete != null) {
            String preferredPosition = athlete.getPreferredPosition() == null
                    ? "N/A"
                    : athlete.getPreferredPosition().getCode() + " - " + athlete.getPreferredPosition().getLabel();
            prompt.append("- Age: ").append(athlete.getApproximateAge() != null ? athlete.getApproximateAge() : "N/A").append("\n");
            prompt.append("- Position: ").append(request.getPosition() != null ? request.getPosition() : preferredPosition).append("\n");
            prompt.append("- Skill Level: ").append(request.getSkillLevel() != null ? request.getSkillLevel() : "INTERMEDIATE").append("\n");
            prompt.append("- Height: ").append(athlete.getHeightCm() != null ? athlete.getHeightCm() + "cm" : "N/A").append("\n");
            prompt.append("- Weight: ").append(athlete.getWeightKg() != null ? athlete.getWeightKg() + "kg" : "N/A").append("\n");
            prompt.append("- Dominant hand: ").append(athlete.getDominantHand() != null ? athlete.getDominantHand() : "N/A").append("\n");
            prompt.append("- Wingspan: ").append(athlete.getWingspanCm() != null ? athlete.getWingspanCm() + "cm" : "N/A").append("\n");
            prompt.append("- Vertical jump: ").append(athlete.getVerticalJumpCm() != null ? athlete.getVerticalJumpCm() + "cm" : "N/A").append("\n");
        }
        
        // Goal
        prompt.append("\nGoal:\n");
        prompt.append("- ").append(request.getGoal() != null ? request.getGoal() : "Improve overall basketball skills").append("\n");
        
        prompt.append("- Primary skill focus: ").append(request.getSkillFocus() != null ? request.getSkillFocus() : "GENERAL").append("\n");
        prompt.append("- Prioritize exercises whose category, title, tags and instructions directly train this skill; do not fill sessions with unrelated exercises.\n");

        // Availability
        prompt.append("\nAvailability:\n");
        prompt.append("- Sessions per week: ").append(request.getSessionsPerWeek() != null ? request.getSessionsPerWeek() : 3).append("\n");
        prompt.append("- Session duration: ").append(request.getSessionDurationMinutes() != null ? request.getSessionDurationMinutes() : 60).append(" minutes\n");
        
        // Additional notes
        if (request.getAdditionalNotes() != null && !request.getAdditionalNotes().trim().isEmpty()) {
            prompt.append("\nAdditional Requirements:\n");
            prompt.append("- ").append(request.getAdditionalNotes()).append("\n");
        }
        
        // Exercise constraints
        prompt.append("\nExercise Catalog:\n");
        prompt.append("Use ONLY exercises from this catalog. Each exercise must include the exercise ID:\n");
        for (String exercise : availableExercises) {
            prompt.append("- ").append(exercise).append("\n");
        }
        
        // Output format
        prompt.append("\nRequirements:\n");
        prompt.append("- Return valid JSON only, without Markdown or explanations outside the JSON\n");
        prompt.append("- Use the exact exercise IDs and names from the public catalog; never invent or modify an exercise ID\n");
        prompt.append("- Include warm-up and cool-down only when suitable exercises exist in the public catalog\n");
        prompt.append("- Each week should have exactly ").append(request.getSessionsPerWeek()).append(" training days\n");
        prompt.append("- Each session should not exceed ").append(request.getSessionDurationMinutes()).append(" minutes\n");
        prompt.append("- Keep the sum of exercise durations in each session within the requested session duration\n");
        prompt.append("- Progress difficulty appropriately across weeks\n");
        
        // JSON Structure
        prompt.append("\nJSON Structure:\n");
        prompt.append("{\n");
        prompt.append("  \"title\": \"Program Title\",\n");
        prompt.append("  \"weeks\": [\n");
        prompt.append("    {\n");
        prompt.append("      \"week\": 1,\n");
        prompt.append("      \"days\": [\n");
        prompt.append("        {\n");
        prompt.append("          \"day\": 1,\n");
        prompt.append("          \"title\": \"Session Title\",\n");
        prompt.append("          \"exercises\": [\n");
        prompt.append("            {\n");
        prompt.append("              \"exerciseId\": \"uuid-exercise\",\n");
        prompt.append("              \"name\": \"Exercise Name\",\n");
        prompt.append("              \"durationMinutes\": 10,\n");
        prompt.append("              \"repetitions\": 50,\n");
        prompt.append("              \"notes\": \"Technique tips\"\n");
        prompt.append("            }\n");
        prompt.append("          ]\n");
        prompt.append("        }\n");
        prompt.append("      ]\n");
        prompt.append("    }\n");
        prompt.append("  ]\n");
        prompt.append("}\n");
        
        String finalPrompt = prompt.toString();
        log.debug("Generated AI prompt: {}", finalPrompt);
        
        return finalPrompt;
    }
}
