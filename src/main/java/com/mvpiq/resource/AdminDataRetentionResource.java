package com.mvpiq.resource;

import com.mvpiq.enums.UserRole;
import com.mvpiq.security.RoleBasedSecurityService;
import com.mvpiq.service.DataRetentionHoldService;
import io.quarkus.security.Authenticated;
import jakarta.enterprise.context.RequestScoped;
import jakarta.inject.Inject;
import jakarta.ws.rs.*;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

@Path("/api/admin/data-retention/holds")
@RequestScoped
@Authenticated
@Consumes(MediaType.APPLICATION_JSON)
@Produces(MediaType.APPLICATION_JSON)
public class AdminDataRetentionResource {
    @Inject RoleBasedSecurityService security;
    @Inject DataRetentionHoldService holds;

    public record CreateHoldRequest(String holdCode, OffsetDateTime expiresAt) {}

    @GET
    @Path("/users/{userId}")
    public List<DataRetentionHoldService.HoldItem> list(@PathParam("userId") UUID userId) {
        requireAdmin();
        return holds.listHolds(userId);
    }

    @POST
    @Path("/users/{userId}")
    public Response create(@PathParam("userId") UUID userId, CreateHoldRequest request) {
        requireAdmin();
        if (request == null) throw new BadRequestException("Hold details are required.");
        return Response.status(Response.Status.CREATED)
                .entity(holds.createHold(userId, request.holdCode(), request.expiresAt(),
                        security.getCurrentUserId()))
                .build();
    }

    @DELETE
    @Path("/{holdId}")
    public Response release(@PathParam("holdId") UUID holdId) {
        requireAdmin();
        holds.releaseHold(holdId, security.getCurrentUserId());
        return Response.noContent().build();
    }

    private void requireAdmin() {
        if (!security.hasAssignedRole(UserRole.ADMIN)) {
            throw new ForbiddenException("An active administrator is required.");
        }
    }
}
