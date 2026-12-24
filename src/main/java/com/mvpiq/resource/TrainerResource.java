package com.mvpiq.resource;

import com.mvpiq.dto.ApiResponse;
import com.mvpiq.dto.TrainerFollowDTO;
import com.mvpiq.dto.PlayerDTO;
import com.mvpiq.dto.UserDTO;
import com.mvpiq.enums.UserRole;
import com.mvpiq.model.TrainerFollows;
import com.mvpiq.model.Player;
import com.mvpiq.model.User;
import com.mvpiq.security.RoleBasedSecurityService;
import com.mvpiq.security.AthleteDataAccessPolicy;
import com.mvpiq.service.TrainerService;
import com.mvpiq.service.TrainingService;
import io.quarkus.security.Authenticated;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import jakarta.ws.rs.*;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import lombok.extern.slf4j.Slf4j;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@Path("/api/trainer")
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
@Slf4j
@Authenticated
public class TrainerResource {

    @Inject
    TrainerService trainerService;

    @Inject
    TrainingService trainingService;

    @Inject
    RoleBasedSecurityService securityService;

    @Inject
    AthleteDataAccessPolicy athleteDataAccessPolicy;

    /** Searches only trainers whose public profile is enabled. */
    @GET
    @Path("/search")
    @Transactional
    public Response searchPublicTrainers(@QueryParam("query") String query) {
        return Response.ok(ApiResponse.success(
                trainerService.searchPublicTrainers(query),
                "Public trainer profiles retrieved")).build();
    }

    /** Returns a public trainer profile only while the owner keeps public visibility enabled. */
    @GET
    @Path("/public/{trainerId}")
    @Transactional
    public Response getPublicTrainerProfile(@PathParam("trainerId") UUID trainerId) {
        return trainerService.getPublicTrainerProfile(trainerId)
                .map(profile -> Response.ok(ApiResponse.success(profile, "Public trainer profile retrieved")).build())
                .orElseGet(() -> Response.status(Response.Status.NOT_FOUND)
                        .entity(ApiResponse.error("Trainer profile not found or not public")).build());
    }

    /** Public profile visitors can view only public programs owned by a currently public Trainer. */
    @GET
    @Path("/public/{trainerId}/programs")
    @Transactional
    public Response getPublicTrainerPrograms(@PathParam("trainerId") UUID trainerId) {
        return Response.ok(trainingService.getPublicProgramsByTrainer(trainerId)).build();
    }

    /** Lists only programs authored by the authenticated trainer. */
    @GET
    @Path("/{trainerId}/programs")
    @Transactional
    public Response getTrainerPrograms(@PathParam("trainerId") UUID trainerId) {
        UUID authenticatedTrainerId = requireTrainer(trainerId);
        return Response.ok(trainingService.getTrainerProgramViews(authenticatedTrainerId)).build();
    }

    /** Lists assignments issued by this trainer; assignments without current consent are omitted. */
    @GET
    @Path("/{trainerId}/assignments")
    @Transactional
    public Response getTrainerAssignments(@PathParam("trainerId") UUID trainerId) {
        UUID authenticatedTrainerId = requireTrainer(trainerId);
        return Response.ok(trainingService.getTrainerAssignments(authenticatedTrainerId)).build();
    }

    @POST
    @Path("/follow")
    @Transactional
    public Response followPlayer(Map<String, Object> request) {
        UUID trainerId = requireTrainer(requestedId(request, "trainerId"));
        UUID playerId = requiredId(request, "playerId");
        try {
            TrainerFollows follow = trainerService.followPlayer(trainerId, playerId);
            return Response.status(Response.Status.CREATED)
                    .entity(ApiResponse.success(toSafeFollowDto(follow), "Player followed successfully")).build();
        } catch (WebApplicationException e) {
            throw e;
        } catch (Exception e) {
            log.error("Error following player", e);
            return Response.status(Response.Status.INTERNAL_SERVER_ERROR)
                    .entity(ApiResponse.error("Unable to update follow relationship")).build();
        }
    }

    @DELETE
    @Path("/follow")
    public Response unfollowPlayer(@QueryParam("trainerId") UUID trainerId, @QueryParam("playerId") UUID playerId) {
        trainerId = requireTrainer(trainerId);
        try {
            trainerService.unfollowPlayer(trainerId, playerId);
            return Response.ok(ApiResponse.success("Player unfollowed successfully")).build();
        } catch (Exception e) {
            log.error("Error unfollowing player", e);
            return Response.status(Response.Status.BAD_REQUEST)
                    .entity(ApiResponse.error("Error unfollowing player")).build();
        }
    }

    @GET
    @Path("/follows/{trainerId}")
    @Transactional
    public Response getTrainerFollows(@PathParam("trainerId") UUID trainerId) {
        trainerId = requireTrainer(trainerId);
        try {
            List<TrainerFollowDTO> follows = trainerService.getTrainerFollows(trainerId).stream()
                    .map(this::toSafeFollowDto)
                    .toList();
            return Response.ok(ApiResponse.success(follows, "Trainer follows retrieved successfully")).build();
        } catch (Exception e) {
            log.error("Error retrieving trainer follows", e);
            return Response.status(Response.Status.INTERNAL_SERVER_ERROR)
                    .entity(ApiResponse.error("Error retrieving follows")).build();
        }
    }

    @GET
    @Path("/followers/{playerId}")
    @Transactional
    public Response getPlayerFollowers(@PathParam("playerId") UUID playerId) {
        requireOwnerOrAdmin(playerId);
        try {
            List<TrainerFollowDTO> followers = trainerService.getPlayerFollowers(playerId).stream()
                    .map(this::toSafeFollowDto)
                    .toList();
            return Response.ok(ApiResponse.success(followers, "Player followers retrieved successfully")).build();
        } catch (Exception e) {
            log.error("Error retrieving player followers", e);
            return Response.status(Response.Status.INTERNAL_SERVER_ERROR)
                    .entity(ApiResponse.error("Error retrieving followers")).build();
        }
    }

    @GET
    @Path("/follow/check")
    @Transactional
    public Response isFollowingPlayer(@QueryParam("trainerId") UUID trainerId, @QueryParam("playerId") UUID playerId) {
        trainerId = requireTrainer(trainerId);
        try {
            boolean isFollowing = trainerService.isFollowingPlayer(trainerId, playerId);
            return Response.ok(ApiResponse.success(Map.of("isFollowing", isFollowing), "Follow status checked successfully")).build();
        } catch (Exception e) {
            log.error("Error checking follow status", e);
            return Response.status(Response.Status.INTERNAL_SERVER_ERROR)
                    .entity(ApiResponse.error("Error checking follow status")).build();
        }
    }

    @GET
    @Path("/stats/{trainerId}")
    public Response getTrainerStats(@PathParam("trainerId") UUID trainerId) {
        trainerId = requireTrainer(trainerId);
        try {
            Map<String, Object> stats = trainerService.getTrainerStats(trainerId);
            return Response.ok(ApiResponse.success(stats, "Trainer stats retrieved successfully")).build();
        } catch (Exception e) {
            log.error("Error retrieving trainer stats", e);
            return Response.status(Response.Status.INTERNAL_SERVER_ERROR)
                    .entity(ApiResponse.error("Error retrieving stats")).build();
        }
    }

    @GET
    @Path("/players/{trainerId}/progress")
    public Response getTrainerPlayersProgress(@PathParam("trainerId") UUID trainerId) {
        UUID authenticatedTrainerId = requireTrainer(trainerId);
        List<Map<String, Object>> progress = trainerService.getTrainerPlayersProgress(authenticatedTrainerId);
        return Response.ok(ApiResponse.success(progress, "Authorized athlete progress retrieved")).build();
    }

    @GET
    @Path("/players/{playerId}/details")
    public Response getPlayerDetailsForTrainer(@PathParam("playerId") UUID playerId,
                                               @QueryParam("trainerId") UUID trainerId) {
        UUID authenticatedTrainerId = requireTrainer(trainerId);
        requireAthleteDataAccess(authenticatedTrainerId, playerId);
        try {
            return trainerService.getPlayerDetailsForTrainer(authenticatedTrainerId, playerId)
                    .map(details -> Response.ok(ApiResponse.success(details, "Player details retrieved")).build())
                    .orElseGet(() -> Response.status(Response.Status.NOT_FOUND)
                            .entity(ApiResponse.error("Player not found")).build());
        } catch (SecurityException e) {
            throw new ForbiddenException(e.getMessage());
        }
    }

    @POST
    @Path("/feedback")
    public Response addPlayerFeedback(Map<String, Object> request) {
        UUID authenticatedTrainerId = requireTrainer(requestedId(request, "trainerId"));
        UUID playerId = requiredId(request, "playerId");
        Object feedbackValue = request.get("feedback");
        if (feedbackValue == null || feedbackValue.toString().isBlank()) {
            throw new BadRequestException("feedback is required");
        }
        requireAthleteDataAccess(authenticatedTrainerId, playerId);
        try {
            trainerService.addPlayerFeedback(authenticatedTrainerId, playerId, feedbackValue.toString().trim());
            return Response.status(Response.Status.CREATED)
                    .entity(ApiResponse.success("Feedback created")).build();
        } catch (SecurityException e) {
            throw new ForbiddenException(e.getMessage());
        }
    }

    @GET
    @Path("/follow-count/{trainerId}")
    public Response getTrainerFollowCount(@PathParam("trainerId") UUID trainerId) {
        try {
            long count = trainerService.getTrainerFollowCount(trainerId);
            return Response.ok(ApiResponse.success(Map.of("count", count), "Follow count retrieved successfully")).build();
        } catch (Exception e) {
            log.error("Error retrieving follow count", e);
            return Response.status(Response.Status.INTERNAL_SERVER_ERROR)
                    .entity(ApiResponse.error("Error retrieving follow count")).build();
        }
    }

    @GET
    @Path("/follower-count/{playerId}")
    public Response getPlayerFollowerCount(@PathParam("playerId") UUID playerId) {
        try {
            long count = trainerService.getPlayerFollowerCount(playerId);
            return Response.ok(ApiResponse.success(Map.of("count", count), "Follower count retrieved successfully")).build();
        } catch (Exception e) {
            log.error("Error retrieving follower count", e);
            return Response.status(Response.Status.INTERNAL_SERVER_ERROR)
                    .entity(ApiResponse.error("Error retrieving follower count")).build();
        }
    }

    private void requireAthleteDataAccess(UUID trainerId, UUID athleteId) {
        if (!athleteDataAccessPolicy.canTrainerAccess(trainerId, athleteId)) {
            throw new ForbiddenException("An active trainer assignment and current athlete consent are required");
        }
    }

    /**
     * A follow is a public/social relationship only. Private athlete data and
     * trainer feedback stay unavailable until formal consent-based assignments exist.
     */
    private Response trainerAssignmentRequired() {
        return Response.status(Response.Status.FORBIDDEN)
                .entity(ApiResponse.error(
                        "A formal, active trainer-athlete assignment with athlete consent is required. A follow does not grant access to private training data."))
                .build();
    }

    private TrainerFollowDTO toSafeFollowDto(TrainerFollows follow) {
        User trainer = follow.getTrainer();
        UserDTO trainerDto = trainer != null
                && Boolean.TRUE.equals(trainer.getPublicProfile())
                && trainer.getDeletedAt() == null
                && "ACTIVE".equals(trainer.getStatus())
                ? UserDTO.builder()
                    .id(trainer.getId())
                    .username(trainer.getUsername())
                    .displayName(trainer.getDisplayName())
                    .build()
                : null;

        PlayerDTO playerDto = null;
        if (follow.getPlayer() instanceof Player player
                && Boolean.TRUE.equals(player.getPublicProfile())
                && player.getDeletedAt() == null
                && "ACTIVE".equals(player.getStatus())) {
            playerDto = PlayerDTO.builder()
                    .id(player.getId())
                    .username(player.getUsername())
                    .displayName(player.getDisplayName())
                    .avatarUrl(player.getAvatarUrl())
                    .verified(player.getVerified())
                    .publicProfile(true)
                    .level(player.getLevel())
                    .build();
        }

        return TrainerFollowDTO.builder()
                .id(follow.getId())
                .trainerId(trainer != null ? trainer.getId() : null)
                .playerId(follow.getPlayer() != null ? follow.getPlayer().getId() : null)
                .createdAt(follow.getCreatedAt())
                .trainer(trainerDto)
                .player(playerDto)
                .build();
    }

    private UUID requireTrainer(UUID requestedTrainerId) {
        UUID currentUserId = securityService.getCurrentUserId();
        if (currentUserId == null) throw new NotAuthorizedException("Authentication required");
        if (!securityService.hasRole(UserRole.TRAINER)) throw new ForbiddenException("Trainer role required");
        if (requestedTrainerId != null && !requestedTrainerId.equals(currentUserId)) {
            throw new ForbiddenException("The supplied trainer ID does not match the authenticated account");
        }
        return currentUserId;
    }

    private void requireOwnerOrAdmin(UUID ownerId) {
        if (!securityService.isOwner(ownerId) && !securityService.hasRole(UserRole.ADMIN)) {
            throw new ForbiddenException("You can only view your own followers");
        }
    }

    private UUID requestedId(Map<String, Object> request, String key) {
        if (request == null) throw new BadRequestException("Request body is required");
        Object value = request.get(key);
        if (value == null) return null;
        try {
            return UUID.fromString(value.toString());
        } catch (IllegalArgumentException e) {
            throw new BadRequestException("Invalid " + key);
        }
    }

    private UUID requiredId(Map<String, Object> request, String key) {
        UUID value = requestedId(request, key);
        if (value == null) throw new BadRequestException(key + " is required");
        return value;
    }
}
