package com.mvpiq.resource;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import com.mvpiq.enums.UserRole;
import com.mvpiq.enums.SourceType;
import com.mvpiq.enums.GenerationStatus;
import com.mvpiq.dto.TrainingProgramUpsertDTO;
import com.mvpiq.dto.TrainingProgramViewDTO;
import com.mvpiq.dto.TrainingProgramAssignmentRequestDTO;
import com.mvpiq.dto.TrainingProgramAssignmentStatusDTO;
import com.mvpiq.dto.TrainingProgramInterestRequestCreateDTO;
import com.mvpiq.dto.TrainingProgramInterestRequestStatusDTO;
import com.mvpiq.model.TrainingProgram;
import com.mvpiq.model.User;
import com.mvpiq.repositories.TrainingProgramRepository;
import com.mvpiq.repositories.UserRepository;
import jakarta.transaction.Transactional;
import java.time.OffsetDateTime;
import java.util.List;
import com.mvpiq.security.RoleBasedSecurityService;
import com.mvpiq.service.TrainingService;
import jakarta.annotation.security.RolesAllowed;
import io.quarkus.security.Authenticated;
import jakarta.inject.Inject;
import jakarta.ws.rs.*;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import java.util.UUID;

@Path("/api/training")
@Authenticated
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
public class TrainingResource {

    @Inject
    ObjectMapper objectMapper;

    @Inject
    TrainingService trainingService;

    @Inject
    RoleBasedSecurityService securityService;

    @Inject
    TrainingProgramRepository programRepository;

    @Inject
    UserRepository userRepository;

    /** Public catalogue; private athlete sessions and statistics require authentication. */
    @GET
    @Path("/programs")
    public Response getPrograms() {
        return Response.ok(trainingService.getPublicProgramViews()).build();
    }

    /** Create a private-by-default manual program owned by the authenticated trainer. */
    @POST
    @Path("/programs")
    @Transactional
    public Response createProgram(TrainingProgramUpsertDTO request) {
        UUID ownerId = requireTrainerOrAdmin();
        validateProgramRequest(request, true);
        User owner = userRepository.findById(ownerId);
        if (owner == null) throw new NotFoundException("User not found");

        OffsetDateTime now = OffsetDateTime.now();
        boolean isPublic = Boolean.TRUE.equals(request.getIsPublic());
        TrainingProgram program = TrainingProgram.builder()
                .owner(owner)
                .title(request.getTitle().trim())
                .description(normalize(request.getDescription()))
                .programJson(toJsonNode(request.getProgramJson() != null ? request.getProgramJson() : java.util.Map.of("weeks", List.of())))
                .isPublic(isPublic)
                .createdAt(now)
                .updatedAt(now)
                .estimatedDurationMinutes(request.getEstimatedDurationMinutes())
                .difficulty(normalize(request.getDifficulty()))
                .tags(toJsonNode(request.getTags() != null ? request.getTags().stream().map(String::trim).filter(s -> !s.isEmpty()).distinct().toList() : List.of()))
                .publishedAt(isPublic ? now : null)
                .sourceType(SourceType.MANUAL)
                .generatedByAi(false)
                .generationStatus(GenerationStatus.COMPLETED)
                .build();
        programRepository.persist(program);
        return Response.status(Response.Status.CREATED)
                .entity(trainingService.toProgramView(program))
                .build();
    }

    /** Edit only a manual program owned by the current trainer (or by an administrator). */
    @PUT
    @Path("/programs/{programId}")
    @Transactional
    public Response updateProgram(@PathParam("programId") UUID programId, TrainingProgramUpsertDTO request) {
        UUID currentUserId = requireTrainerOrAdmin();
        if (request == null) throw new BadRequestException("Request body is required");
        TrainingProgram program = programRepository.findById(programId);
        if (program == null) throw new NotFoundException("Training program not found");
        if (program.getOwner() == null) throw new NotFoundException("Training program not found");
        if (!program.getOwner().getId().equals(currentUserId) && !securityService.hasRole(UserRole.ADMIN)) {
            throw new ForbiddenException("You can only edit your own training programs");
        }
        if (program.getSourceType() != SourceType.MANUAL) {
            throw new ForbiddenException("AI-generated programs must be adapted through the AI training workflow");
        }
        validateProgramRequest(request, false);

        if (request.getTitle() != null) program.setTitle(request.getTitle().trim());
        if (request.getDescription() != null) program.setDescription(normalize(request.getDescription()));
        if (request.getProgramJson() != null) program.setProgramJson(toJsonNode(request.getProgramJson()));
        if (request.getEstimatedDurationMinutes() != null) program.setEstimatedDurationMinutes(request.getEstimatedDurationMinutes());
        if (request.getDifficulty() != null) program.setDifficulty(request.getDifficulty().trim().toUpperCase());
        if (request.getTags() != null) program.setTags(toJsonNode(request.getTags().stream().map(String::trim).filter(s -> !s.isEmpty()).distinct().toList()));
        if (request.getIsPublic() != null) {
            program.setIsPublic(request.getIsPublic());
            program.setPublishedAt(Boolean.TRUE.equals(request.getIsPublic())
                    ? (program.getPublishedAt() != null ? program.getPublishedAt() : OffsetDateTime.now())
                    : null);
        }
        program.setUpdatedAt(OffsetDateTime.now());
        return Response.ok(trainingService.toProgramView(program)).build();
    }

    /** Assign an owned program to an athlete with an active trainer assignment and current consent. */
    @POST
    @Path("/programs/{programId}/assignments")
    @Transactional
    public Response assignProgram(@PathParam("programId") UUID programId, TrainingProgramAssignmentRequestDTO request) {
        UUID trainerId = requireTrainerOrAdmin();
        if (request == null || request.getAthleteId() == null) {
            throw new BadRequestException("Athlete ID is required");
        }
        try {
            var assignment = trainingService.assignProgram(
                    trainerId, programId, request.getAthleteId(),
                    request.getStartsAt(), request.getTargetEndAt(), request.getNotes());
            return Response.status(Response.Status.CREATED).entity(assignment).build();
        } catch (SecurityException e) {
            throw new ForbiddenException(e.getMessage());
        } catch (IllegalStateException e) {
            throw new jakarta.ws.rs.ClientErrorException(e.getMessage(), Response.Status.CONFLICT);
        } catch (IllegalArgumentException e) {
            if ("Training program not found".equals(e.getMessage())) throw new NotFoundException(e.getMessage());
            throw new BadRequestException(e.getMessage());
        }
    }

    /** Athletes can see only assignments addressed to their authenticated account. */
    @GET
    @Path("/assignments/mine")
    @Transactional
    public Response getMyProgramAssignments() {
        UUID currentUserId = securityService.getCurrentUserId();
        if (currentUserId == null) throw new NotAuthorizedException("Authentication required");
        return Response.ok(trainingService.getAthleteAssignments(currentUserId)).build();
    }

    /** Athlete progress and trainer cancellation are the only non-admin transitions. */
    @PATCH
    @Path("/assignments/{assignmentId}/status")
    @Transactional
    public Response updateAssignmentStatus(@PathParam("assignmentId") UUID assignmentId,
                                           TrainingProgramAssignmentStatusDTO request) {
        UUID currentUserId = securityService.getCurrentUserId();
        if (currentUserId == null) throw new NotAuthorizedException("Authentication required");
        if (request == null || request.getStatus() == null) throw new BadRequestException("Status is required");
        try {
            var assignment = trainingService.updateAssignmentStatus(
                    currentUserId, securityService.hasRole(UserRole.ADMIN), assignmentId, request.getStatus());
            return Response.ok(assignment).build();
        } catch (SecurityException e) {
            throw new ForbiddenException(e.getMessage());
        } catch (IllegalStateException e) {
            throw new BadRequestException(e.getMessage());
        } catch (IllegalArgumentException e) {
            if ("Training assignment not found".equals(e.getMessage())) throw new NotFoundException(e.getMessage());
            throw new BadRequestException(e.getMessage());
        }
    }

    /** A player can request contact about a currently public trainer program. This is not consent or an assignment. */
    @POST
    @Path("/programs/{programId}/interest")
    @Transactional
    public Response requestProgramInterest(@PathParam("programId") UUID programId,
                                           TrainingProgramInterestRequestCreateDTO request) {
        UUID athleteId = requirePlayer();
        var result = trainingService.requestProgramInterest(
                athleteId, programId, request == null ? null : request.getMessage());
        return Response.status(Response.Status.CREATED).entity(result).build();
    }

    @GET
    @Path("/program-interest/mine")
    @Transactional
    public Response getMyProgramInterestRequests() {
        return Response.ok(trainingService.getMyProgramInterestRequests(requirePlayer())).build();
    }

    @GET
    @Path("/program-interest/inbox")
    @Transactional
    public Response getTrainerProgramInterestRequests() {
        return Response.ok(trainingService.getTrainerProgramInterestRequests(requireTrainerOrAdmin())).build();
    }

    @PATCH
    @Path("/program-interest/{requestId}")
    @Transactional
    public Response respondToProgramInterestRequest(@PathParam("requestId") UUID requestId,
                                                    TrainingProgramInterestRequestStatusDTO request) {
        if (request == null || request.getStatus() == null) throw new BadRequestException("Status is required");
        return Response.ok(trainingService.respondToProgramInterestRequest(
                requireTrainerOrAdmin(), requestId, request.getStatus())).build();
    }

    @DELETE
    @Path("/program-interest/{requestId}")
    @Transactional
    public Response withdrawProgramInterestRequest(@PathParam("requestId") UUID requestId) {
        trainingService.withdrawProgramInterestRequest(requirePlayer(), requestId);
        return Response.noContent().build();
    }

    private UUID requirePlayer() {
        UUID currentUserId = securityService.getCurrentUserId();
        if (currentUserId == null) throw new NotAuthorizedException("Authentication required");
        if (!securityService.hasRole(UserRole.PLAYER)) {
            throw new ForbiddenException("Player role required");
        }
        return currentUserId;
    }

    private UUID requireTrainerOrAdmin() {
        UUID currentUserId = securityService.getCurrentUserId();
        if (currentUserId == null) throw new NotAuthorizedException("Authentication required");
        if (!securityService.hasRole(UserRole.TRAINER) && !securityService.hasRole(UserRole.ADMIN)) {
            throw new ForbiddenException("Trainer role required");
        }
        return currentUserId;
    }

    private void validateProgramRequest(TrainingProgramUpsertDTO request, boolean creating) {
        if (request == null) throw new BadRequestException("Request body is required");
        if (creating && (request.getTitle() == null || request.getTitle().isBlank())) {
            throw new BadRequestException("Program title is required");
        }
        if (request.getTitle() != null && (request.getTitle().isBlank() || request.getTitle().trim().length() > 200)) {
            throw new BadRequestException("Program title must contain 1 to 200 characters");
        }
        if (request.getEstimatedDurationMinutes() != null
                && (request.getEstimatedDurationMinutes() < 1 || request.getEstimatedDurationMinutes() > 1440)) {
            throw new BadRequestException("Estimated duration must be between 1 and 1440 minutes");
        }
        if (request.getDifficulty() != null
                && !List.of("BEGINNER", "INTERMEDIATE", "ADVANCED").contains(request.getDifficulty().trim().toUpperCase())) {
            throw new BadRequestException("Difficulty must be BEGINNER, INTERMEDIATE or ADVANCED");
        }
        if (request.getTags() != null) {
            if (request.getTags().size() > 20 || request.getTags().stream().anyMatch(tag -> tag == null || tag.trim().isEmpty() || tag.trim().length() > 40)) {
                throw new BadRequestException("A maximum of 20 non-empty tags of up to 40 characters is allowed");
            }
        }
        if (request.getProgramJson() != null
                && !(request.getProgramJson() instanceof java.util.Map<?, ?>)
                && !(request.getProgramJson() instanceof List<?>)) {
            throw new BadRequestException("Program structure must be a JSON object or array");
        }
        validateProgramStructure(request.getProgramJson());
    }

    private void validateProgramStructure(Object value) {
        if (!(value instanceof java.util.Map<?, ?> root) || !root.containsKey("weeks")) return;
        Object rawWeeks = root.get("weeks");
        if (!(rawWeeks instanceof List<?> weeks)) throw new BadRequestException("Program weeks must be a JSON array");
        if (weeks.isEmpty() || weeks.size() > 12) throw new BadRequestException("A program must contain between 1 and 12 weeks");
        for (int weekIndex = 0; weekIndex < weeks.size(); weekIndex++) {
            Object rawWeek = weeks.get(weekIndex);
            if (!(rawWeek instanceof java.util.Map<?, ?> week)) throw new BadRequestException("Each program week must be an object");
            Object rawDays = week.get("days");
            if (!(rawDays instanceof List<?> days) || days.isEmpty() || days.size() > 14) {
                throw new BadRequestException("Each week must contain between 1 and 14 sessions");
            }
            for (Object rawDay : days) {
                if (!(rawDay instanceof java.util.Map<?, ?> day)) throw new BadRequestException("Each program session must be an object");
                Object rawExercises = day.get("exercises");
                if (!(rawExercises instanceof List<?> exercises) || exercises.isEmpty() || exercises.size() > 100) {
                    throw new BadRequestException("Each session must contain between 1 and 100 exercises");
                }
            }
        }
    }

    private JsonNode toJsonNode(Object value) {
        return objectMapper.valueToTree(value);
    }

    private String normalize(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    @GET
    @Path("/sessions/{userId}")
    @RolesAllowed({"PLAYER", "ADMIN"})
    public Response getUserSessions(@PathParam("userId") UUID userId) {
        requireOwnerOrAdmin(userId);
        return Response.ok(trainingService.getUserSessions(userId)).build();
    }

    @GET
    @Path("/stats/{userId}")
    @RolesAllowed({"PLAYER", "ADMIN"})
    public Response getUserStats(@PathParam("userId") UUID userId) {
        requireOwnerOrAdmin(userId);
        return Response.ok(trainingService.getUserStats(userId)).build();
    }

    private void requireOwnerOrAdmin(UUID ownerId) {
        if (!securityService.isOwner(ownerId) && !securityService.hasRole(UserRole.ADMIN)) {
            throw new ForbiddenException("You can only access your own training data");
        }
    }
}
