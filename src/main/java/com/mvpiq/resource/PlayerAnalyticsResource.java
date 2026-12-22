package com.mvpiq.resource;

import com.mvpiq.dto.CareerStatsDTO;
import com.mvpiq.service.ShotAnalyticsService;
import com.mvpiq.security.RoleBasedSecurityService;
import com.mvpiq.enums.UserRole;
import io.quarkus.security.Authenticated;
import jakarta.annotation.security.RolesAllowed;
import jakarta.inject.Inject;
import jakarta.ws.rs.*;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import java.util.UUID;

/**
 * Endpoint analytics a livello di player (non di sessione specifica).
 * Path: /api/workouts/player/analytics/...
 *
 * Separato da ShotAnalyticsResource che usa /api/workouts/{sessionId}/analytics/...
 * Il FE chiama: GET /api/workouts/player/analytics/career-stats?userId={id}
 */
@Path("/api/workouts/player/analytics")
@Produces(MediaType.APPLICATION_JSON)
@Authenticated
public class PlayerAnalyticsResource {

    @Inject
    ShotAnalyticsService analyticsService;

    @Inject
    RoleBasedSecurityService securityService;

    @GET
    @Path("/career-stats")
    @RolesAllowed({"PLAYER", "TRAINER", "ADMIN"})
    public Response getCareerStats(@QueryParam("userId") UUID userId) {
        userId = requireOwnerOrAdmin(userId);
        CareerStatsDTO careerStats = analyticsService.getPlayerCareerStats(userId);
        return Response.ok(careerStats).build();
    }

    private UUID requireOwnerOrAdmin(UUID requestedUserId) {
        UUID currentUserId = securityService.getCurrentUserId();
        if (currentUserId == null) throw new NotAuthorizedException("Authentication required");
        if (requestedUserId != null && !requestedUserId.equals(currentUserId)
                && !securityService.hasRole(UserRole.ADMIN)) {
            throw new ForbiddenException("You can only access your own career analytics");
        }
        return requestedUserId != null && securityService.hasRole(UserRole.ADMIN)
                ? requestedUserId : currentUserId;
    }
}
