package com.mvpiq.resource;

import com.mvpiq.dto.EventDTO;
import com.mvpiq.dto.EventLocationDTO;
import com.mvpiq.dto.EventParticipantDTO;
import com.mvpiq.security.RoleBasedSecurityService;
import com.mvpiq.service.EventService;
import io.quarkus.security.Authenticated;
import jakarta.inject.Inject;
import jakarta.ws.rs.*;
import jakarta.annotation.security.RolesAllowed;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import java.util.List;
import java.util.UUID;

@Path("/api")
@Consumes(MediaType.APPLICATION_JSON)
@Produces(MediaType.APPLICATION_JSON)
public class EventResource {

    @Inject
    EventService service;

    @Inject
    RoleBasedSecurityService securityService;

    @GET
    @Path("/events")
    public List<EventDTO> listUpcoming(@QueryParam("type") String type) {
        return service.getUpcomingEvents(type);
    }

    /** Public events can be read anonymously; private details use the authenticated principal. */
    @GET
    @Path("/events/{eventId}")
    public EventDTO get(@PathParam("eventId") UUID eventId, @QueryParam("userId") UUID legacyUserId) {
        UUID currentUserId = securityService.isAnonymous() ? null : securityService.getCurrentUserId();
        if (legacyUserId != null && !legacyUserId.equals(currentUserId)) {
            throw new ForbiddenException("The supplied user ID does not match the authenticated account");
        }
        return service.getById(eventId, currentUserId);
    }

    @GET
    @Path("/events/user/{userId}")
    @RolesAllowed({"PLAYER", "TRAINER", "CREATOR", "ADMIN"})
    @Authenticated
    public List<EventDTO> getByCreator(@PathParam("userId") UUID userId) {
        return service.getByCreator(requireCurrentUser(userId));
    }

    @GET
    @Path("/events/participant/{userId}")
    @RolesAllowed({"PLAYER", "TRAINER", "CREATOR", "ADMIN"})
    @Authenticated
    public List<EventDTO> getByParticipant(@PathParam("userId") UUID userId) {
        return service.getByParticipant(requireCurrentUser(userId));
    }

    @POST
    @Path("/events")
    @RolesAllowed({"PLAYER", "TRAINER", "CREATOR", "ADMIN"})
    @Authenticated
    public Response create(@QueryParam("creatorId") UUID legacyCreatorId, EventDTO dto) {
        EventDTO created = service.create(requireCurrentUser(legacyCreatorId), dto);
        return Response.status(Response.Status.CREATED).entity(created).build();
    }

    @PUT
    @Path("/events/{eventId}")
    @RolesAllowed({"PLAYER", "TRAINER", "CREATOR", "ADMIN"})
    @Authenticated
    public EventDTO update(@QueryParam("creatorId") UUID legacyCreatorId,
                           @PathParam("eventId") UUID eventId, EventDTO dto) {
        return service.update(requireCurrentUser(legacyCreatorId), eventId, dto);
    }

    @DELETE
    @Path("/events/{eventId}")
    @RolesAllowed({"PLAYER", "TRAINER", "CREATOR", "ADMIN"})
    @Authenticated
    public Response delete(@QueryParam("creatorId") UUID legacyCreatorId,
                           @PathParam("eventId") UUID eventId) {
        service.delete(requireCurrentUser(legacyCreatorId), eventId);
        return Response.noContent().build();
    }

    @POST
    @Path("/events/{eventId}/join")
    @RolesAllowed({"PLAYER", "TRAINER", "CREATOR", "ADMIN"})
    @Authenticated
    public Response join(@PathParam("eventId") UUID eventId, @QueryParam("userId") UUID legacyUserId) {
        EventParticipantDTO participant = service.join(requireCurrentUser(legacyUserId), eventId);
        return Response.status(Response.Status.CREATED).entity(participant).build();
    }

    @DELETE
    @Path("/events/{eventId}/leave")
    @RolesAllowed({"PLAYER", "TRAINER", "CREATOR", "ADMIN"})
    @Authenticated
    public Response leave(@PathParam("eventId") UUID eventId, @QueryParam("userId") UUID legacyUserId) {
        service.leave(requireCurrentUser(legacyUserId), eventId);
        return Response.noContent().build();
    }

    @POST
    @Path("/events/{eventId}/invite")
    @RolesAllowed({"PLAYER", "TRAINER", "CREATOR", "ADMIN"})
    @Authenticated
    public Response invite(@PathParam("eventId") UUID eventId,
                           @QueryParam("creatorId") UUID legacyCreatorId,
                           UUID targetUserId) {
        EventParticipantDTO participant = service.invite(requireCurrentUser(legacyCreatorId), eventId, targetUserId);
        return Response.status(Response.Status.CREATED).entity(participant).build();
    }

    @PUT
    @Path("/events/{eventId}/rsvp")
    @RolesAllowed({"PLAYER", "TRAINER", "CREATOR", "ADMIN"})
    @Authenticated
    public EventParticipantDTO updateRsvp(@PathParam("eventId") UUID eventId,
                                          @QueryParam("userId") UUID legacyUserId,
                                          @QueryParam("status") String status) {
        return service.updateRsvp(requireCurrentUser(legacyUserId), eventId, status);
    }

    @GET
    @Path("/events/{eventId}/participants")
    @RolesAllowed({"PLAYER", "TRAINER", "CREATOR", "ADMIN"})
    @Authenticated
    public List<EventParticipantDTO> getParticipants(@PathParam("eventId") UUID eventId,
                                                     @QueryParam("rsvpStatus") String rsvpStatus) {
        UUID currentUserId = requireCurrentUser(null);
        service.requireParticipantsAccess(eventId, currentUserId);
        return service.getParticipants(eventId, rsvpStatus);
    }

    @GET
    @Path("/event-locations")
    public List<EventLocationDTO> getLocations(@QueryParam("city") String city) {
        return service.getLocations(city);
    }

    @RolesAllowed({"TRAINER", "CREATOR", "ADMIN"})
    @POST
    @Path("/event-locations")
    @Authenticated
    public Response createLocation(@QueryParam("userId") UUID legacyUserId, EventLocationDTO dto) {
        EventLocationDTO created = service.createLocation(requireCurrentUser(legacyUserId), dto);
        return Response.status(Response.Status.CREATED).entity(created).build();
    }

    private UUID requireCurrentUser(UUID requestedUserId) {
        UUID currentUserId = securityService.getCurrentUserId();
        if (currentUserId == null) throw new NotAuthorizedException("Authentication required");
        if (requestedUserId != null && !requestedUserId.equals(currentUserId)) {
            throw new ForbiddenException("The supplied user ID does not match the authenticated account");
        }
        return currentUserId;
    }
}
