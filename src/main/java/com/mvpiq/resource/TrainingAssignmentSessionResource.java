package com.mvpiq.resource;

import com.mvpiq.dto.TrainingAssignmentSessionCompletionDTO;
import com.mvpiq.dto.TrainingAssignmentSessionRequestDTO;
import com.mvpiq.enums.UserRole;
import com.mvpiq.model.TrainingAssignmentSession;
import com.mvpiq.model.TrainingProgramAssignment;
import com.mvpiq.repositories.TrainingAssignmentSessionRepository;
import com.mvpiq.repositories.TrainingProgramAssignmentRepository;
import com.mvpiq.security.AthleteDataAccessPolicy;
import com.mvpiq.security.RoleBasedSecurityService;
import io.quarkus.security.Authenticated;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import jakarta.ws.rs.*;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Path("/api/training/assignments/{assignmentId}/sessions")
@Authenticated
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
public class TrainingAssignmentSessionResource {
    @Inject TrainingProgramAssignmentRepository assignmentRepository;
    @Inject TrainingAssignmentSessionRepository sessionRepository;
    @Inject RoleBasedSecurityService security;
    @Inject AthleteDataAccessPolicy accessPolicy;

    @GET @Transactional
    public Response list(@PathParam("assignmentId") UUID assignmentId) {
        TrainingProgramAssignment assignment = getAssignment(assignmentId);
        requireReadAccess(assignment);
        return Response.ok(sessionRepository.findByAssignment(assignmentId)).build();
    }

    @POST @Transactional
    public Response create(@PathParam("assignmentId") UUID assignmentId, TrainingAssignmentSessionRequestDTO request) {
        TrainingProgramAssignment assignment = getAssignment(assignmentId);
        requireTrainerOwner(assignment);
        requireActiveAssignment(assignment);
        validate(request, true);
        TrainingAssignmentSession session = TrainingAssignmentSession.builder()
            .assignment(assignment)
            .weekNumber(request.getWeekNumber())
            .sessionNumber(request.getSessionNumber())
            .title(request.getTitle().trim())
            .scheduledAt(request.getScheduledAt())
            .plannedDurationMinutes(request.getPlannedDurationMinutes())
            .exercises(request.getExercises() == null ? List.of() : request.getExercises())
            .trainerNotes(normalize(request.getTrainerNotes()))
            .status("PLANNED")
            .build();
        sessionRepository.persist(session);
        return Response.status(Response.Status.CREATED).entity(session).build();
    }

    @PUT @Path("/{sessionId}") @Transactional
    public Response update(@PathParam("assignmentId") UUID assignmentId,
                           @PathParam("sessionId") UUID sessionId,
                           TrainingAssignmentSessionRequestDTO request) {
        TrainingProgramAssignment assignment = getAssignment(assignmentId);
        requireTrainerOwner(assignment);
        requireActiveAssignment(assignment);
        TrainingAssignmentSession session = getSession(assignmentId, sessionId);
        if (!"PLANNED".equals(session.getStatus())) throw new ClientErrorException("Only planned sessions can be edited", Response.Status.CONFLICT);
        validate(request, false);
        if (request.getWeekNumber() != null) session.setWeekNumber(request.getWeekNumber());
        if (request.getSessionNumber() != null) session.setSessionNumber(request.getSessionNumber());
        if (request.getTitle() != null) session.setTitle(request.getTitle().trim());
        if (request.getScheduledAt() != null) session.setScheduledAt(request.getScheduledAt());
        if (request.getPlannedDurationMinutes() != null) session.setPlannedDurationMinutes(request.getPlannedDurationMinutes());
        if (request.getExercises() != null) session.setExercises(request.getExercises());
        if (request.getTrainerNotes() != null) session.setTrainerNotes(normalize(request.getTrainerNotes()));
        return Response.ok(session).build();
    }

    @POST @Path("/{sessionId}/start") @Transactional
    public Response start(@PathParam("assignmentId") UUID assignmentId, @PathParam("sessionId") UUID sessionId) {
        TrainingProgramAssignment assignment = getAssignment(assignmentId);
        requireAthleteOwner(assignment);
        TrainingAssignmentSession session = getSession(assignmentId, sessionId);
        if (!"PLANNED".equals(session.getStatus())) throw new ClientErrorException("Only planned sessions can be started", Response.Status.CONFLICT);
        if (!"ASSIGNED".equals(assignment.getStatus()) && !"IN_PROGRESS".equals(assignment.getStatus()))
            throw new ClientErrorException("The assigned program is not active", Response.Status.CONFLICT);
        session.setStatus("IN_PROGRESS");
        session.setStartedAt(OffsetDateTime.now());
        if ("ASSIGNED".equals(assignment.getStatus())) assignment.setStatus("IN_PROGRESS");
        return Response.ok(session).build();
    }

    @POST @Path("/{sessionId}/complete") @Transactional
    public Response complete(@PathParam("assignmentId") UUID assignmentId,
                             @PathParam("sessionId") UUID sessionId,
                             TrainingAssignmentSessionCompletionDTO request) {
        TrainingProgramAssignment assignment = getAssignment(assignmentId);
        requireAthleteOwner(assignment);
        requireActiveAssignment(assignment);
        TrainingAssignmentSession session = getSession(assignmentId, sessionId);
        if (!"IN_PROGRESS".equals(session.getStatus())) throw new ClientErrorException("Only in-progress sessions can be completed", Response.Status.CONFLICT);
        if (request == null) throw new BadRequestException("Completion details are required");
        if (request.getActualDurationMinutes() != null && (request.getActualDurationMinutes() < 1 || request.getActualDurationMinutes() > 1440))
            throw new BadRequestException("Actual duration must be between 1 and 1440 minutes");
        if (request.getPerceivedEffort() != null && (request.getPerceivedEffort() < 1 || request.getPerceivedEffort() > 10))
            throw new BadRequestException("Perceived effort must be between 1 and 10");
        if (request.getAthleteNotes() != null && request.getAthleteNotes().length() > 2000)
            throw new BadRequestException("Athlete notes cannot exceed 2000 characters");
        session.setActualDurationMinutes(request.getActualDurationMinutes());
        session.setPerceivedEffort(request.getPerceivedEffort());
        session.setAthleteNotes(normalize(request.getAthleteNotes()));
        session.setCompletedAt(OffsetDateTime.now());
        session.setStatus("COMPLETED");
        return Response.ok(session).build();
    }

    @POST @Path("/{sessionId}/cancel") @Transactional
    public Response cancel(@PathParam("assignmentId") UUID assignmentId, @PathParam("sessionId") UUID sessionId) {
        TrainingProgramAssignment assignment = getAssignment(assignmentId);
        requireTrainerOwner(assignment);
        requireActiveAssignment(assignment);
        TrainingAssignmentSession session = getSession(assignmentId, sessionId);
        if (!"PLANNED".equals(session.getStatus())) throw new ClientErrorException("Only planned sessions can be cancelled", Response.Status.CONFLICT);
        session.setStatus("CANCELLED");
        return Response.ok(session).build();
    }

    private TrainingProgramAssignment getAssignment(UUID id) {
        TrainingProgramAssignment value = assignmentRepository.findById(id);
        if (value == null) throw new NotFoundException("Training assignment not found");
        return value;
    }
    private TrainingAssignmentSession getSession(UUID assignmentId, UUID sessionId) {
        TrainingAssignmentSession value = sessionRepository.findById(sessionId);
        if (value == null || value.getAssignment() == null || !assignmentId.equals(value.getAssignment().getId()))
            throw new NotFoundException("Training session not found");
        return value;
    }
    private void requireActiveAssignment(TrainingProgramAssignment assignment) {
        if (!"ASSIGNED".equals(assignment.getStatus()) && !"IN_PROGRESS".equals(assignment.getStatus())) {
            throw new ClientErrorException("Sessions can only be managed while the assigned program is active", Response.Status.CONFLICT);
        }
    }

    private void requireReadAccess(TrainingProgramAssignment assignment) {
        UUID userId = currentUser();
        if (security.hasRole(UserRole.ADMIN) || userId.equals(assignment.getAthlete().getId())) return;
        if (userId.equals(assignment.getTrainer().getId()) && accessPolicy.canTrainerAccess(userId, assignment.getAthlete().getId())) return;
        throw new ForbiddenException("You cannot access these training sessions");
    }
    private void requireTrainerOwner(TrainingProgramAssignment assignment) {
        UUID userId = currentUser();
        if (security.hasRole(UserRole.ADMIN)) return;
        if (!userId.equals(assignment.getTrainer().getId()) || !accessPolicy.canTrainerAccess(userId, assignment.getAthlete().getId()))
            throw new ForbiddenException("An active trainer assignment and current athlete consent are required");
    }
    private void requireAthleteOwner(TrainingProgramAssignment assignment) {
        UUID userId = currentUser();
        if (!userId.equals(assignment.getAthlete().getId()) && !security.hasRole(UserRole.ADMIN))
            throw new ForbiddenException("Only the assigned athlete can update session progress");
    }
    private UUID currentUser() {
        UUID id = security.getCurrentUserId();
        if (id == null) throw new NotAuthorizedException("Authentication required");
        return id;
    }
    private void validate(TrainingAssignmentSessionRequestDTO request, boolean creating) {
        if (request == null) throw new BadRequestException("Request body is required");
        if (creating && (request.getTitle() == null || request.getTitle().isBlank()
                || request.getScheduledAt() == null || request.getWeekNumber() == null
                || request.getSessionNumber() == null))
            throw new BadRequestException("Title, week, session number and scheduled date/time are required");
        if (request.getTitle() != null && (request.getTitle().isBlank() || request.getTitle().trim().length() > 200))
            throw new BadRequestException("Title must contain 1 to 200 characters");
        if (request.getWeekNumber() != null && (request.getWeekNumber() < 1 || request.getWeekNumber() > 12))
            throw new BadRequestException("Week number must be between 1 and 12");
        if (request.getSessionNumber() != null && (request.getSessionNumber() < 1 || request.getSessionNumber() > 14))
            throw new BadRequestException("Session number must be between 1 and 14");
        if (request.getScheduledAt() != null && request.getScheduledAt().isBefore(OffsetDateTime.now().minusDays(1)))
            throw new BadRequestException("Scheduled date/time cannot be in the past");
        if (request.getPlannedDurationMinutes() != null && (request.getPlannedDurationMinutes() < 1 || request.getPlannedDurationMinutes() > 1440))
            throw new BadRequestException("Planned duration must be between 1 and 1440 minutes");
        if (request.getTrainerNotes() != null && request.getTrainerNotes().length() > 2000)
            throw new BadRequestException("Trainer notes cannot exceed 2000 characters");
        if (request.getExercises() != null && !(request.getExercises() instanceof List<?>))
            throw new BadRequestException("Exercises must be a JSON array");
        if (request.getExercises() instanceof List<?> exercises && exercises.size() > 100)
            throw new BadRequestException("A session cannot contain more than 100 exercises");
    }
    private String normalize(String value) { return value == null || value.isBlank() ? null : value.trim(); }
}