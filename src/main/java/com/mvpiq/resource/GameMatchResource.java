package com.mvpiq.resource;

import com.mvpiq.dto.GameMatchRequest;
import com.mvpiq.dto.GameMatchResponse;
import com.mvpiq.dto.GameMatchUpdateRequest;
import com.mvpiq.enums.UserRole;
import com.mvpiq.security.RoleBasedSecurityService;
import com.mvpiq.service.GameMatchService;
import io.quarkus.security.Authenticated;
import jakarta.annotation.security.RolesAllowed;
import jakarta.inject.Inject;
import jakarta.validation.Valid;
import jakarta.ws.rs.*;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import java.util.UUID;

@Path("/api/game-matches")
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
@Authenticated
public class GameMatchResource {

    @Inject
    GameMatchService service;

    @Inject
    RoleBasedSecurityService securityService;

    @POST
    @RolesAllowed({"PLAYER", "TRAINER"})
    public Response create(@QueryParam("userId") UUID requestedUserId, @Valid GameMatchRequest request) {
        UUID currentUserId = requireCurrentUser(requestedUserId);
        return Response.status(Response.Status.CREATED)
                .entity(GameMatchResponse.from(service.create(currentUserId, request))).build();
    }

    @GET
    @RolesAllowed({"PLAYER", "TRAINER"})
    public Response list(@QueryParam("userId") UUID requestedUserId) {
        UUID currentUserId = requireCurrentUser(requestedUserId);
        return Response.ok(service.list(currentUserId).stream().map(GameMatchResponse::from).toList()).build();
    }

    @GET
    @Path("/{id}")
    @RolesAllowed({"PLAYER", "TRAINER"})
    public Response get(@PathParam("id") UUID id, @QueryParam("userId") UUID requestedUserId) {
        UUID currentUserId = requireCurrentUser(requestedUserId);
        return Response.ok(GameMatchResponse.from(service.get(id, currentUserId))).build();
    }

    @PUT
    @Path("/{id}")
    @RolesAllowed({"PLAYER", "TRAINER"})
    public Response update(@PathParam("id") UUID id, @QueryParam("userId") UUID requestedUserId,
                           @Valid GameMatchUpdateRequest request) {
        UUID currentUserId = requireCurrentUser(requestedUserId);
        return Response.ok(GameMatchResponse.from(service.update(id, currentUserId, request))).build();
    }

    @POST
    @Path("/{id}/clock/start")
    @RolesAllowed({"PLAYER", "TRAINER"})
    public Response start(@PathParam("id") UUID id, @QueryParam("userId") UUID requestedUserId) {
        UUID currentUserId = requireCurrentUser(requestedUserId);
        return Response.ok(GameMatchResponse.from(service.startClock(id, currentUserId))).build();
    }

    @POST
    @Path("/{id}/clock/stop")
    @RolesAllowed({"PLAYER", "TRAINER"})
    public Response stop(@PathParam("id") UUID id, @QueryParam("userId") UUID requestedUserId) {
        UUID currentUserId = requireCurrentUser(requestedUserId);
        return Response.ok(GameMatchResponse.from(service.stopClock(id, currentUserId))).build();
    }

    @DELETE
    @Path("/{id}")
    @RolesAllowed({"PLAYER", "TRAINER"})
    public Response delete(@PathParam("id") UUID id, @QueryParam("userId") UUID requestedUserId) {
        UUID currentUserId = requireCurrentUser(requestedUserId);
        service.delete(id, currentUserId);
        return Response.noContent().build();
    }

    private UUID requireCurrentUser(UUID requestedUserId) {
        UUID currentUserId = securityService.getCurrentUserId();
        if (currentUserId == null) throw new NotAuthorizedException("Authentication required");
        if (requestedUserId != null && !requestedUserId.equals(currentUserId)) {
            throw new ForbiddenException("The supplied user ID does not match the authenticated account");
        }
        if (!securityService.hasRole(UserRole.PLAYER) && !securityService.hasRole(UserRole.TRAINER)) {
            throw new ForbiddenException("Player or Trainer role required");
        }
        return currentUserId;
    }
}
