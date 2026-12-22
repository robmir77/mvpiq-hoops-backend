package com.mvpiq.resource;

import com.mvpiq.dto.ApiResponse;
import com.mvpiq.enums.UserRole;
import com.mvpiq.model.TrainerFollows;
import com.mvpiq.security.RoleBasedSecurityService;
import com.mvpiq.service.TrainerService;
import io.quarkus.security.Authenticated;
import jakarta.inject.Inject;
import jakarta.ws.rs.*;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import lombok.extern.slf4j.Slf4j;

import java.util.List;
import java.util.Map;
import java.util.Optional;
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
    RoleBasedSecurityService securityService;

    @POST
    @Path("/follow")
    public Response followPlayer(Map<String, Object> request) {
        UUID trainerId = requireTrainer(requestedId(request, "trainerId"));
        UUID playerId = requiredId(request, "playerId");
        try {
            TrainerFollows follow = trainerService.followPlayer(trainerId, playerId);
            return Response.status(Response.Status.CREATED)
                    .entity(ApiResponse.success(follow, "Player followed successfully")).build();
        } catch (Exception e) {
            log.error("Error following player", e);
            return Response.status(Response.Status.BAD_REQUEST)
                    .entity(ApiResponse.error("Error following player")).build();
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
    public Response getTrainerFollows(@PathParam("trainerId") UUID trainerId) {
        trainerId = requireTrainer(trainerId);
        try {
            List<TrainerFollows> follows = trainerService.getTrainerFollows(trainerId);
            return Response.ok(ApiResponse.success(follows, "Trainer follows retrieved successfully")).build();
        } catch (Exception e) {
            log.error("Error retrieving trainer follows", e);
            return Response.status(Response.Status.INTERNAL_SERVER_ERROR)
                    .entity(ApiResponse.error("Error retrieving follows")).build();
        }
    }

    @GET
    @Path("/followers/{playerId}")
    public Response getPlayerFollowers(@PathParam("playerId") UUID playerId) {
        requireOwnerOrAdmin(playerId);
        try {
            List<TrainerFollows> followers = trainerService.getPlayerFollowers(playerId);
            return Response.ok(ApiResponse.success(followers, "Player followers retrieved successfully")).build();
        } catch (Exception e) {
            log.error("Error retrieving player followers", e);
            return Response.status(Response.Status.INTERNAL_SERVER_ERROR)
                    .entity(ApiResponse.error("Error retrieving followers")).build();
        }
    }

    @GET
    @Path("/follow/check")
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
        trainerId = requireTrainer(trainerId);
        try {
            List<Map<String, Object>> progress = trainerService.getTrainerPlayersProgress(trainerId);
            return Response.ok(ApiResponse.success(progress, "Players progress retrieved successfully")).build();
        } catch (Exception e) {
            log.error("Error retrieving players progress", e);
            return Response.status(Response.Status.INTERNAL_SERVER_ERROR)
                    .entity(ApiResponse.error("Error retrieving progress")).build();
        }
    }

    @GET
    @Path("/players/{playerId}/details")
    public Response getPlayerDetailsForTrainer(@PathParam("playerId") UUID playerId,
                                               @QueryParam("trainerId") UUID trainerId) {
        trainerId = requireTrainer(trainerId);
        try {
            Optional<Map<String, Object>> details = trainerService.getPlayerDetailsForTrainer(trainerId, playerId);
            if (details.isPresent()) {
                return Response.ok(ApiResponse.success(details.get(), "Player details retrieved successfully")).build();
            }
            return Response.status(Response.Status.NOT_FOUND)
                    .entity(ApiResponse.error("Player details not found")).build();
        } catch (Exception e) {
            log.error("Error retrieving player details", e);
            return Response.status(Response.Status.INTERNAL_SERVER_ERROR)
                    .entity(ApiResponse.error("Error retrieving player details")).build();
        }
    }

    @POST
    @Path("/feedback")
    public Response addPlayerFeedback(Map<String, Object> request) {
        UUID trainerId = requireTrainer(requestedId(request, "trainerId"));
        UUID playerId = requiredId(request, "playerId");
        String feedback = request.get("feedback") instanceof String value ? value : null;
        if (feedback == null || feedback.isBlank()) throw new BadRequestException("feedback is required");
        try {
            trainerService.addPlayerFeedback(trainerId, playerId, feedback);
            return Response.ok(ApiResponse.success("Feedback added successfully")).build();
        } catch (Exception e) {
            log.error("Error adding feedback", e);
            return Response.status(Response.Status.BAD_REQUEST)
                    .entity(ApiResponse.error("Error adding feedback")).build();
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
