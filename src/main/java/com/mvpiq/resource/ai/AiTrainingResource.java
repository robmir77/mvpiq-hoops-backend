package com.mvpiq.resource.ai;

import com.mvpiq.dto.ApiResponse;
import com.mvpiq.dto.ai.TrainingGenerationRequestDTO;
import com.mvpiq.dto.ai.AiTrainingSessionUpdateDTO;
import com.mvpiq.dto.ai.AiTrainingSessionProgressDTO;
import com.mvpiq.model.AiTrainingScheduledSession;
import com.mvpiq.service.ai.AiTrainingCalendarService;
import com.mvpiq.model.TrainingProgram;
import com.mvpiq.service.ai.AiTrainingService;
import com.mvpiq.security.RoleBasedSecurityService;
import jakarta.annotation.security.RolesAllowed;
import jakarta.inject.Inject;
import jakarta.ws.rs.*;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import lombok.Getter;
import lombok.Setter;
import lombok.extern.slf4j.Slf4j;

import java.util.List;
import java.util.UUID;
import java.time.OffsetDateTime;

@Path("/api/ai/training-programs")
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
@RolesAllowed({"PLAYER", "ADMIN"})
@Slf4j
public class AiTrainingResource {
    
    @Inject
    AiTrainingService aiTrainingService;
    
    @Inject
    RoleBasedSecurityService securityService;

    @Inject
    AiTrainingCalendarService calendarService;
    
    @POST
    @Path("/generate")
    public Response generateTrainingProgram(TrainingGenerationRequestDTO request) {
        UUID userId = requireCurrentUser();
        if (request == null) throw new BadRequestException("Training request is required");
        validateGenerationRequest(request);
        if (!aiTrainingService.hasPublicExercisesForSkillFocus(request.getSkillFocus())) {
            throw new BadRequestException("No public exercises are available for the selected skill yet");
        }
        try {
            log.info("Generating training program for authenticated athlete: {}", userId);
            request.setAthleteId(userId);
            
            TrainingProgram program = aiTrainingService.generateTrainingProgram(request);
            
            return Response.status(Response.Status.CREATED)
                    .entity(ApiResponse.success(program, "Training program generation started"))
                    .build();
                    
        } catch (Exception e) {
            log.error("Error generating training program", e);
            return Response.status(Response.Status.INTERNAL_SERVER_ERROR)
                    .entity(ApiResponse.error("Failed to generate training program: " + e.getMessage()))
                    .build();
        }
    }
    
    @GET
    @Path("/{athleteId}")
    public Response getAthleteTrainingPrograms(@PathParam("athleteId") UUID athleteId) {
        requireOwnerOrAdmin(athleteId);
        try {
            // This would be implemented in TrainingProgramRepository
            List<TrainingProgram> programs = aiTrainingService.getAthletePrograms(athleteId);
            
            return Response.ok(ApiResponse.success(programs, "Training programs retrieved successfully"))
                    .build();
                    
        } catch (Exception e) {
            log.error("Error retrieving training programs for athlete: {}", athleteId, e);
            return Response.status(Response.Status.INTERNAL_SERVER_ERROR)
                    .entity(ApiResponse.error("Failed to retrieve training programs: " + e.getMessage()))
                    .build();
        }
    }
    
    @GET
    @Path("/program/{programId}")
    public Response getTrainingProgram(@PathParam("programId") UUID programId) {
        TrainingProgram authorizedProgram = requireProgramOwner(programId);
        try {
            TrainingProgram program = aiTrainingService.getProgramById(programId);
            
            if (program == null) {
                return Response.status(Response.Status.NOT_FOUND)
                        .entity(ApiResponse.error("Training program not found"))
                        .build();
            }
            
            return Response.ok(ApiResponse.success(program, "Training program retrieved successfully"))
                    .build();
                    
        } catch (Exception e) {
            log.error("Error retrieving training program: {}", programId, e);
            return Response.status(Response.Status.INTERNAL_SERVER_ERROR)
                    .entity(ApiResponse.error("Failed to retrieve training program: " + e.getMessage()))
                    .build();
        }
    }
    
    @POST
    @Path("/{programId}/regenerate")
    public Response regenerateTrainingProgram(@PathParam("programId") UUID programId) {
        TrainingProgram authorizedProgram = requireProgramOwner(programId);
        try {
            log.info("Regenerating training program: {}", programId);
            
            TrainingProgram regeneratedProgram = aiTrainingService.regenerateProgram(programId);
            
            return Response.status(Response.Status.CREATED)
                    .entity(ApiResponse.success(regeneratedProgram, "Training program regenerated successfully"))
                    .build();
                    
        } catch (Exception e) {
            log.error("Error regenerating training program: {}", programId, e);
            return Response.status(Response.Status.INTERNAL_SERVER_ERROR)
                    .entity(ApiResponse.error("Failed to regenerate training program: " + e.getMessage()))
                    .build();
        }
    }
    
    @GET
    @Path("/status/{programId}")
    public Response getGenerationStatus(@PathParam("programId") UUID programId) {
        TrainingProgram authorizedProgram = requireProgramOwner(programId);
        try {
            TrainingProgram program = aiTrainingService.getProgramById(programId);
            
            if (program == null) {
                return Response.status(Response.Status.NOT_FOUND)
                        .entity(ApiResponse.error("Training program not found"))
                        .build();
            }
            
            return Response.ok(ApiResponse.success(
                    new GenerationStatusDTO(program.getGenerationStatus(), program.getGeneratedAt()),
                    "Generation status retrieved successfully"))
                    .build();
                    
        } catch (Exception e) {
            log.error("Error retrieving generation status for program: {}", programId, e);
            return Response.status(Response.Status.INTERNAL_SERVER_ERROR)
                    .entity(ApiResponse.error("Failed to retrieve generation status: " + e.getMessage()))
                    .build();
        }
    }
    
    // DTO for generation status response
    @Setter
    @Getter
    public static class GenerationStatusDTO {
        // Getters and setters
        private String status;
        private java.time.OffsetDateTime generatedAt;
        
        public GenerationStatusDTO(com.mvpiq.enums.GenerationStatus status, java.time.OffsetDateTime generatedAt) {
            this.status = status.name();
            this.generatedAt = generatedAt;
        }

    }


    @GET
    @Path("/sessions")
    public Response getPersonalTrainingCalendar(@QueryParam("from") String from, @QueryParam("to") String to) {
        UUID athleteId = requireCurrentUser();
        try {
            OffsetDateTime start = OffsetDateTime.parse(from);
            OffsetDateTime end = OffsetDateTime.parse(to);
            return Response.ok(ApiResponse.success(calendarService.list(athleteId, start, end),
                    "Personal AI training calendar retrieved")).build();
        } catch (BadRequestException e) {
            throw e;
        } catch (Exception e) {
            throw new BadRequestException("Calendar range must use ISO-8601 offset date-time values");
        }
    }

    @PATCH
    @Path("/sessions/{sessionId}/reschedule")
    public Response reschedulePersonalSession(@PathParam("sessionId") UUID sessionId, AiTrainingSessionUpdateDTO request) {
        UUID athleteId = requireCurrentUser();
        if (request == null) throw new BadRequestException("Reschedule data is required");
        AiTrainingScheduledSession updated = calendarService.reschedule(
                athleteId, sessionId, request.getScheduledAt(), request.getTimeZoneId());
        return Response.ok(ApiResponse.success(updated, "Training session rescheduled")).build();
    }

    @POST
    @Path("/sessions/{sessionId}/skip")
    public Response skipPersonalSession(@PathParam("sessionId") UUID sessionId) {
        UUID athleteId = requireCurrentUser();
        return Response.ok(ApiResponse.success(calendarService.skip(athleteId, sessionId),
                "Training session skipped")).build();
    }

    @POST
    @Path("/sessions/{sessionId}/start")
    public Response startPersonalSession(@PathParam("sessionId") UUID sessionId) {
        UUID athleteId = requireCurrentUser();
        return Response.ok(ApiResponse.success(calendarService.start(athleteId, sessionId),
                "Training session started")).build();
    }


    @PATCH
    @Path("/sessions/{sessionId}/progress")
    public Response updatePersonalSessionProgress(@PathParam("sessionId") UUID sessionId, AiTrainingSessionProgressDTO request) {
        UUID athleteId = requireCurrentUser();
        if (request == null) throw new BadRequestException("Exercise progress is required");
        return Response.ok(ApiResponse.success(
                calendarService.updateProgress(athleteId, sessionId, request.getCompletedExerciseIds()),
                "Training exercise progress saved")).build();
    }

    @POST
    @Path("/sessions/{sessionId}/complete")
    public Response completePersonalSession(@PathParam("sessionId") UUID sessionId, AiTrainingSessionUpdateDTO request) {
        UUID athleteId = requireCurrentUser();
        return Response.ok(ApiResponse.success(calendarService.complete(athleteId, sessionId, request),
                "Training session completed")).build();
    }

    private void validateGenerationRequest(TrainingGenerationRequestDTO request) {
        if (request.getGoal() == null || request.getGoal().isBlank() || request.getGoal().length() > 160) {
            throw new BadRequestException("Goal must contain between 1 and 160 characters");
        }
        if (request.getAdditionalNotes() != null && request.getAdditionalNotes().length() > 500) {
            throw new BadRequestException("Additional notes must not exceed 500 characters");
        }
        if (request.getSkillFocus() == null || !java.util.Set.of("DRIBBLING", "SHOOTING", "PASSING", "FINISHING", "DEFENSE", "POSITIONING", "GAME_IQ", "ATHLETICISM", "FOOTWORK").contains(request.getSkillFocus())) {
            throw new BadRequestException("Skill focus must be one of the supported basketball skills");
        }
        if (request.getSkillLevel() == null || !java.util.Set.of("BEGINNER", "INTERMEDIATE", "ADVANCED").contains(request.getSkillLevel())) {
            throw new BadRequestException("Skill level must be BEGINNER, INTERMEDIATE or ADVANCED");
        }
        if (request.getSessionsPerWeek() == null || request.getSessionsPerWeek() < 1 || request.getSessionsPerWeek() > 7) {
            throw new BadRequestException("Sessions per week must be between 1 and 7");
        }
        if (request.getTrainingDaysOfWeek() == null
                || request.getTrainingDaysOfWeek().size() != request.getSessionsPerWeek()
                || request.getTrainingDaysOfWeek().stream().anyMatch(day -> day == null || day < 1 || day > 7)
                || request.getTrainingDaysOfWeek().stream().distinct().count() != request.getTrainingDaysOfWeek().size()) {
            throw new BadRequestException("Select one unique training day for each weekly session (Monday=1 to Sunday=7)");
        }
        if (request.getPreferredTrainingTime() == null
                || !request.getPreferredTrainingTime().matches("^(?:[01]\\d|2[0-3]):[0-5]\\d$")) {
            throw new BadRequestException("Preferred training time must use HH:mm format");
        }
        try {
            java.time.ZoneId.of(request.getTimeZoneId());
        } catch (Exception e) {
            throw new BadRequestException("A valid time zone is required");
        }
        if (request.getSessionDurationMinutes() == null || request.getSessionDurationMinutes() < 20 || request.getSessionDurationMinutes() > 180) {
            throw new BadRequestException("Session duration must be between 20 and 180 minutes");
        }
        if (request.getWeeks() == null || request.getWeeks() < 1 || request.getWeeks() > 12) {
            throw new BadRequestException("Program duration must be between 1 and 12 weeks");
        }
        if (request.getAdditionalNotes() != null && request.getAdditionalNotes().length() > 500) {
            throw new BadRequestException("Additional notes cannot exceed 500 characters");
        }
        if (request.getPosition() != null && request.getPosition().length() > 30) {
            throw new BadRequestException("Position cannot exceed 30 characters");
        }
    }
    private UUID requireCurrentUser() {
        UUID currentUserId = securityService.getCurrentUserId();
        if (currentUserId == null) throw new NotAuthorizedException("Authentication required");
        return currentUserId;
    }

    private void requireOwnerOrAdmin(UUID ownerId) {
        UUID currentUserId = requireCurrentUser();
        if (!currentUserId.equals(ownerId) && !securityService.hasRole(com.mvpiq.enums.UserRole.ADMIN)) {
            throw new ForbiddenException("You can only access your own AI training programs");
        }
    }

    private TrainingProgram requireProgramOwner(UUID programId) {
        TrainingProgram program = aiTrainingService.getProgramById(programId);
        if (program == null) throw new NotFoundException("Training program not found");
        if (program.getOwner() == null) throw new NotFoundException("Training program not found");
        requireOwnerOrAdmin(program.getOwner().getId());
        return program;
    }

}
