package com.mvpiq.resource;

import com.mvpiq.dto.CreateFriendRequestDTO;
import com.mvpiq.dto.FriendRequestDTO;
import com.mvpiq.dto.FriendUserDTO;
import com.mvpiq.service.FriendshipService;
import jakarta.inject.Inject;
import jakarta.ws.rs.*;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import java.util.List;
import java.util.UUID;

@Path("/api/friends")
@Consumes(MediaType.APPLICATION_JSON)
@Produces(MediaType.APPLICATION_JSON)
public class FriendshipResource {
    @Inject FriendshipService service;

    @GET
    @Path("/{userId}")
    public List<FriendUserDTO> friends(@PathParam("userId") UUID userId) {
        return service.getFriends(userId);
    }

    @GET
    @Path("/{userId}/requests/incoming")
    public List<FriendRequestDTO> incoming(@PathParam("userId") UUID userId) {
        return service.getIncoming(userId);
    }

    @GET
    @Path("/{userId}/requests/outgoing")
    public List<FriendRequestDTO> outgoing(@PathParam("userId") UUID userId) {
        return service.getOutgoing(userId);
    }

    @GET
    @Path("/{userId}/suggestions")
    public List<FriendUserDTO> suggestions(@PathParam("userId") UUID userId, @QueryParam("q") String query) {
        return service.discover(userId, query);
    }

    @GET
    @Path("/{userId}/blocked")
    public List<FriendUserDTO> blocked(@PathParam("userId") UUID userId) {
        return service.getBlocked(userId);
    }

    @POST
    @Path("/{userId}/requests")
    public Response request(@PathParam("userId") UUID userId, CreateFriendRequestDTO body) {
        if (body == null || body.getTargetUserId() == null) throw new BadRequestException("targetUserId is required");
        FriendRequestDTO result = service.sendRequest(userId, body.getTargetUserId());
        return Response.status(Response.Status.CREATED).entity(result).build();
    }

    @POST
    @Path("/{userId}/requests/{requesterId}/accept")
    public Response accept(@PathParam("userId") UUID userId, @PathParam("requesterId") UUID requesterId) {
        service.accept(userId, requesterId);
        return Response.noContent().build();
    }

    @POST
    @Path("/{userId}/requests/{requesterId}/decline")
    public Response decline(@PathParam("userId") UUID userId, @PathParam("requesterId") UUID requesterId) {
        service.decline(userId, requesterId);
        return Response.noContent().build();
    }

    @DELETE
    @Path("/{userId}/requests/{targetId}")
    public Response cancelRequest(@PathParam("userId") UUID userId, @PathParam("targetId") UUID targetId) {
        service.cancelRequest(userId, targetId);
        return Response.noContent().build();
    }

    @DELETE
    @Path("/{userId}/{friendId}")
    public Response remove(@PathParam("userId") UUID userId, @PathParam("friendId") UUID friendId) {
        service.removeFriend(userId, friendId);
        return Response.noContent().build();
    }

    @POST
    @Path("/{userId}/blocked/{blockedId}")
    public Response block(@PathParam("userId") UUID userId, @PathParam("blockedId") UUID blockedId) {
        service.block(userId, blockedId);
        return Response.noContent().build();
    }

    @DELETE
    @Path("/{userId}/blocked/{blockedId}")
    public Response unblock(@PathParam("userId") UUID userId, @PathParam("blockedId") UUID blockedId) {
        service.unblock(userId, blockedId);
        return Response.noContent().build();
    }
}
