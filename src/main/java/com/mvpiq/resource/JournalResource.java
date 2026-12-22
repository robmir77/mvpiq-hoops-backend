package com.mvpiq.resource;

import com.mvpiq.dto.JournalEntryDTO;
import com.mvpiq.service.JournalService;
import com.mvpiq.security.RoleBasedSecurityService;
import io.quarkus.security.Authenticated;
import jakarta.inject.Inject;
import jakarta.ws.rs.*;
import jakarta.ws.rs.core.MediaType;

import java.util.List;
import java.util.UUID;

@Path("/api/players/{playerId}/journal")
@Consumes(MediaType.APPLICATION_JSON)
@Produces(MediaType.APPLICATION_JSON)
@Authenticated
public class JournalResource {

    @Inject
    JournalService service;

    @Inject
    RoleBasedSecurityService securityService;

    @GET
    public List<JournalEntryDTO> list(@PathParam("playerId") UUID playerId,
                                       @QueryParam("entryType") String entryType) {
        requireOwner(playerId);
        return service.getPlayerEntries(playerId, entryType);
    }

    @GET
    @Path("/{entryId}")
    public JournalEntryDTO get(@PathParam("playerId") UUID playerId,
                               @PathParam("entryId") UUID entryId) {
        requireOwner(playerId);
        return service.getById(playerId, entryId);
    }

    @POST
    public JournalEntryDTO create(@PathParam("playerId") UUID playerId,
                                  JournalEntryDTO dto) {
        requireOwner(playerId);
        return service.create(playerId, dto);
    }

    @DELETE
    @Path("/{entryId}")
    public void delete(@PathParam("playerId") UUID playerId,
                       @PathParam("entryId") UUID entryId) {
        requireOwner(playerId);
        service.delete(playerId, entryId);
    }

    @PUT
    @Path("/{entryId}")
    public JournalEntryDTO update(@PathParam("playerId") UUID playerId,
                                  @PathParam("entryId") UUID entryId,
                                  JournalEntryDTO dto) {
        requireOwner(playerId);
        return service.update(playerId, entryId, dto);
    }

    private void requireOwner(UUID playerId) {
        UUID currentUserId = securityService.getCurrentUserId();
        if (currentUserId == null) throw new NotAuthorizedException("Authentication required");
        if (!currentUserId.equals(playerId)) {
            throw new ForbiddenException("Journal entries are private to their athlete");
        }
    }
}
