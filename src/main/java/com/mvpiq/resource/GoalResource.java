package com.mvpiq.resource;

import com.mvpiq.dto.AthleteGoalDTO;
import com.mvpiq.enums.UserRole;
import com.mvpiq.model.AthleteGoal;
import com.mvpiq.model.Player;
import com.mvpiq.repositories.AthleteGoalsRepository;
import com.mvpiq.repositories.PlayerRepository;
import com.mvpiq.security.RoleBasedSecurityService;
import io.quarkus.security.Authenticated;
import jakarta.annotation.security.RolesAllowed;
import jakarta.enterprise.context.RequestScoped;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import jakarta.ws.rs.*;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

@Path("/api")
@RequestScoped
@Authenticated
@RolesAllowed({"PLAYER", "ADMIN"})
public class GoalResource {

    @Inject
    AthleteGoalsRepository athleteGoalsRepository;

    @Inject
    PlayerRepository playerRepository;

    @Inject
    RoleBasedSecurityService securityService;

    @GET
    @Path("/goals/{athleteId}")
    @Produces(MediaType.APPLICATION_JSON)
    public Response getAthleteGoals(@PathParam("athleteId") UUID athleteId) {
        requireOwnerOrAdmin(athleteId);
        List<AthleteGoalDTO> goals = athleteGoalsRepository.findByPlayerId(athleteId)
                .stream().map(this::toDTO).collect(Collectors.toList());
        return Response.ok(goals).build();
    }

    @POST
    @Path("/goals/{athleteId}")
    @Produces(MediaType.APPLICATION_JSON)
    @Transactional
    public Response createAthleteGoal(@PathParam("athleteId") UUID athleteId, AthleteGoalDTO dto) {
        requireOwnerOrAdmin(athleteId);
        Player player = playerRepository.findByIdOptional(athleteId).orElse(null);
        if (player == null) {
            return Response.status(Response.Status.NOT_FOUND)
                    .entity("Player not found with id: " + athleteId).build();
        }

        AthleteGoal goal = AthleteGoal.builder()
                .player(player)
                .title(dto.getTitle())
                .description(dto.getDescription())
                .currentValue(dto.getCurrentValue())
                .targetValue(dto.getTargetValue())
                .unit(dto.getUnit())
                .status(dto.getStatus() != null ? dto.getStatus() : "ACTIVE")
                .dueDate(dto.getDueDate())
                .completedAt("COMPLETED".equalsIgnoreCase(dto.getStatus()) ? OffsetDateTime.now() : null)
                .priority(dto.getPriority() != null ? dto.getPriority() : "MEDIUM")
                .progressPercentage(dto.getProgressPercentage() != null ? dto.getProgressPercentage() : java.math.BigDecimal.ZERO)
                .createdAt(OffsetDateTime.now())
                .build();
        athleteGoalsRepository.save(goal);
        return Response.ok(toDTO(goal)).build();
    }

    @PUT
    @Path("/goals/{goalId}")
    @Produces(MediaType.APPLICATION_JSON)
    @Transactional
    public Response updateAthleteGoal(@PathParam("goalId") UUID goalId, AthleteGoalDTO dto) {
        AthleteGoal goal = athleteGoalsRepository.findById(goalId);
        if (goal == null) return Response.status(Response.Status.NOT_FOUND).build();
        requireOwnerOrAdmin(goal.getAthleteId());

        goal.setTitle(dto.getTitle());
        goal.setDescription(dto.getDescription());
        goal.setTargetValue(dto.getTargetValue());
        goal.setCurrentValue(dto.getCurrentValue());
        goal.setUnit(dto.getUnit());
        goal.setStatus(dto.getStatus());
        goal.setDueDate(dto.getDueDate());
        goal.setCompletedAt("COMPLETED".equalsIgnoreCase(dto.getStatus())
                ? (goal.getCompletedAt() != null ? goal.getCompletedAt() : OffsetDateTime.now())
                : null);
        if (dto.getPriority() != null) goal.setPriority(dto.getPriority());
        if (dto.getProgressPercentage() != null) goal.setProgressPercentage(dto.getProgressPercentage());
        athleteGoalsRepository.save(goal);
        return Response.ok(toDTO(goal)).build();
    }

    @DELETE
    @Path("/goals/{goalId}")
    @Transactional
    public Response deleteAthleteGoal(@PathParam("goalId") UUID goalId) {
        AthleteGoal goal = athleteGoalsRepository.findById(goalId);
        if (goal == null) return Response.status(Response.Status.NOT_FOUND).build();
        requireOwnerOrAdmin(goal.getAthleteId());
        athleteGoalsRepository.delete(goal);
        return Response.noContent().build();
    }

    private void requireOwnerOrAdmin(UUID ownerId) {
        if (!securityService.isOwner(ownerId) && !securityService.hasRole(UserRole.ADMIN)) {
            throw new ForbiddenException("You can only access your own goals");
        }
    }

    private AthleteGoalDTO toDTO(AthleteGoal goal) {
        return AthleteGoalDTO.builder()
                .id(goal.getId())
                .athleteId(goal.getAthleteId())
                .title(goal.getTitle())
                .description(goal.getDescription())
                .targetValue(goal.getTargetValue())
                .currentValue(goal.getCurrentValue())
                .unit(goal.getUnit())
                .status(goal.getStatus())
                .createdAt(goal.getCreatedAt())
                .dueDate(goal.getDueDate())
                .completedAt(goal.getCompletedAt())
                .priority(goal.getPriority())
                .progressPercentage(goal.getProgressPercentage())
                .build();
    }
}
