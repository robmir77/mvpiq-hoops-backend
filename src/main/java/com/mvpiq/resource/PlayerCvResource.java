package com.mvpiq.resource;

import com.mvpiq.dto.*;
import com.mvpiq.enums.UserRole;
import com.mvpiq.security.RoleBasedSecurityService;
import com.mvpiq.service.PlayerCvService;
import com.mvpiq.service.PdfGenerationService;
import jakarta.annotation.security.RolesAllowed;
import jakarta.inject.Inject;
import jakarta.ws.rs.*;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import java.util.List;
import java.util.UUID;

@Path("/api/players/{playerId}/cv")
@Consumes(MediaType.APPLICATION_JSON)
@Produces(MediaType.APPLICATION_JSON)
public class PlayerCvResource {

    @Inject
    PlayerCvService service;

    @Inject
    PdfGenerationService pdfService;

    @Inject
    RoleBasedSecurityService securityService;

    @GET
    @RolesAllowed({"PLAYER", "TRAINER", "SCOUT", "ADMIN"})
    public PlayerCvDTO get(@PathParam("playerId") UUID playerId) {
        requireReadAccess(playerId);
        return service.getCv(playerId, securityService.isOwner(playerId) || securityService.hasRole(UserRole.ADMIN));
    }

    @GET
    @Path("/pdf")
    @RolesAllowed({"PLAYER", "TRAINER", "SCOUT", "ADMIN"})
    @Produces("application/pdf")
    public Response downloadPdf(@PathParam("playerId") UUID playerId) {
        requireReadAccess(playerId);
        boolean ownerView = securityService.isOwner(playerId) || securityService.hasRole(UserRole.ADMIN);
        byte[] pdfBytes = pdfService.generatePdf(playerId, ownerView);
        return Response.ok(pdfBytes)
                .header("Content-Disposition", "attachment; filename=\"cv-" + playerId + ".pdf\"")
                .build();
    }

    @PUT
    @RolesAllowed({"PLAYER", "ADMIN"})
    public PlayerCvDTO update(@PathParam("playerId") UUID playerId, PlayerCvDTO dto) {
        requireOwnerOrAdmin(playerId);
        return service.updateCv(playerId, dto);
    }

    @POST
    @Path("/share")
    @RolesAllowed({"PLAYER", "ADMIN"})
    public CvSharingDTO enableSharing(@PathParam("playerId") UUID playerId) {
        requireOwnerOrAdmin(playerId);
        return service.enableSharing(playerId);
    }

    @DELETE
    @Path("/share")
    @RolesAllowed({"PLAYER", "ADMIN"})
    public CvSharingDTO disableSharing(@PathParam("playerId") UUID playerId) {
        requireOwnerOrAdmin(playerId);
        return service.disableSharing(playerId);
    }

    @GET
    @Path("/highlights")
    @RolesAllowed({"PLAYER", "TRAINER", "SCOUT", "ADMIN"})
    public List<PlayerCvHighlightDTO> getHighlights(@PathParam("playerId") UUID playerId) {
        requireReadAccess(playerId);
        return service.getHighlights(playerId, securityService.isOwner(playerId) || securityService.hasRole(UserRole.ADMIN));
    }

    @POST
    @Path("/highlights")
    @RolesAllowed({"PLAYER", "ADMIN"})
    public Response addHighlight(@PathParam("playerId") UUID playerId, AddHighlightRequest request) {
        requireOwnerOrAdmin(playerId);
        PlayerCvHighlightDTO result = service.addHighlight(playerId, request);
        return Response.status(Response.Status.CREATED).entity(result).build();
    }

    @DELETE
    @Path("/highlights/{highlightId}")
    @RolesAllowed({"PLAYER", "ADMIN"})
    public Response deleteHighlight(@PathParam("playerId") UUID playerId,
                                    @PathParam("highlightId") UUID highlightId) {
        requireOwnerOrAdmin(playerId);
        service.deleteHighlight(playerId, highlightId);
        return Response.noContent().build();
    }

    private void requireReadAccess(UUID playerId) {
        if (securityService.isOwner(playerId) || securityService.hasRole(UserRole.ADMIN)) return;

        boolean professionalReader = securityService.hasRole(UserRole.TRAINER)
                || securityService.hasRole(UserRole.SCOUT);
        if (!professionalReader || !service.isSharingEnabled(playerId)) {
            throw new ForbiddenException("This athlete CV is not shared with your account");
        }
    }

    private void requireOwnerOrAdmin(UUID playerId) {
        if (!securityService.isOwner(playerId) && !securityService.hasRole(UserRole.ADMIN)) {
            throw new ForbiddenException("You can only manage your own CV");
        }
    }
}
