package com.mvpiq.resource;

import com.mvpiq.enums.UserRole;
import com.mvpiq.security.RoleBasedSecurityService;
import com.mvpiq.service.TrainingService;
import io.quarkus.security.Authenticated;
import jakarta.annotation.security.RolesAllowed;
import jakarta.inject.Inject;
import jakarta.ws.rs.*;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import java.util.UUID;

@Path("/api/training")
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
public class TrainingResource {

    @Inject
    TrainingService trainingService;

    @Inject
    RoleBasedSecurityService securityService;

    /** Public catalogue; private athlete sessions and statistics require authentication. */
    @GET
    @Path("/programs")
    public Response getPrograms() {
        return Response.ok(trainingService.getPublicPrograms()).build();
    }

    @GET
    @Path("/sessions/{userId}")
    @Authenticated
    @RolesAllowed({"PLAYER", "ADMIN"})
    public Response getUserSessions(@PathParam("userId") UUID userId) {
        requireOwnerOrAdmin(userId);
        return Response.ok(trainingService.getUserSessions(userId)).build();
    }

    @GET
    @Path("/stats/{userId}")
    @Authenticated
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
