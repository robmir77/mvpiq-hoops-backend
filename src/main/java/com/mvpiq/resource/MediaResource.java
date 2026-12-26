package com.mvpiq.resource;

import com.mvpiq.dto.MediaAssetDTO;
import com.mvpiq.dto.MediaUpdateRequestDTO;
import com.mvpiq.dto.VideoUploadFormDTO;
import com.mvpiq.enums.UserRole;
import com.mvpiq.security.RoleBasedSecurityService;
import com.mvpiq.service.MediaService;
import com.mvpiq.service.MediaPublicationConsentService;
import io.quarkus.security.Authenticated;
import jakarta.annotation.security.RolesAllowed;
import jakarta.annotation.security.PermitAll;
import jakarta.enterprise.context.RequestScoped;
import jakarta.inject.Inject;
import jakarta.ws.rs.*;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import org.jboss.resteasy.annotations.providers.multipart.MultipartForm;

import java.util.List;
import java.util.UUID;

@Path("/api")
@RequestScoped
public class MediaResource {

    @Inject
    MediaService mediaService;

    @Inject
    RoleBasedSecurityService securityService;

    @Inject
    MediaPublicationConsentService publicationConsentService;

    @GET
    @Path("/videos/{athleteId}")
    @Produces(MediaType.APPLICATION_JSON)
    @Authenticated
    public Response getVideos(@PathParam("athleteId") UUID athleteId,
                              @QueryParam("requesterId") UUID requesterId) {
        UUID currentUserId = requireCurrentUser(requesterId);
        List<MediaAssetDTO> videos = mediaService.getVideosByAthlete(athleteId, currentUserId);
        return Response.ok(videos).build();
    }

    /** Explicitly public catalogue; MediaService returns only PUBLIC assets. */
    @GET
    @Path("/media/public")
    @PermitAll
    @Produces(MediaType.APPLICATION_JSON)
    public Response getPublicMedia() {
        return Response.ok(mediaService.getPublicVideos()).build();
    }

    @POST
    @Path("/videos/upload")
    @Consumes(MediaType.MULTIPART_FORM_DATA)
    @Produces(MediaType.APPLICATION_JSON)
    @RolesAllowed({"PLAYER", "CREATOR", "ADMIN"})
    public Response uploadVideo(@MultipartForm VideoUploadFormDTO form) {
        if (form == null || form.file == null) throw new BadRequestException("Video file is required");
        UUID ownerId = parseOptionalUserId(form.userId);
        UUID currentUserId = requireCurrentUser(ownerId);
        MediaAssetDTO saved = mediaService.uploadVideo(
                form.file, currentUserId, form.title, form.description, form.visibility, form.contentType);
        return Response.ok(saved).build();
    }

    @PUT
    @Path("/media/{mediaId}")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    @RolesAllowed({"PLAYER", "CREATOR", "ADMIN"})
    public Response updateMedia(@PathParam("mediaId") UUID mediaId,
                                @QueryParam("userId") UUID userId,
                                MediaUpdateRequestDTO request) {
        UUID currentUserId = requireCurrentUser(userId);
        return Response.ok(mediaService.updateMedia(currentUserId, mediaId,
                request.getTitle(), request.getDescription(), request.getVisibility())).build();
    }

    public record MediaPublicationConsentRequest(String policyVersion, UUID guardianRelationshipId) {}

    @POST
    @Path("/media/{mediaId}/publication-consent")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    @RolesAllowed({"PLAYER", "GUEST"})
    public Response grantPublicationConsent(@PathParam("mediaId") UUID mediaId,
            MediaPublicationConsentRequest request) {
        if (request == null) throw new BadRequestException("Consent request is required");
        var consent = publicationConsentService.grant(mediaId, requireCurrentUser(null),
                request.policyVersion(), request.guardianRelationshipId());
        return Response.status(Response.Status.CREATED).entity(java.util.Map.of(
                "consentId", consent.getId(), "status", consent.getStatus(), "consentType", consent.getConsentType())).build();
    }

    @DELETE
    @Path("/media/{mediaId}/publication-consent")
    @RolesAllowed({"PLAYER", "GUEST"})
    public Response revokePublicationConsent(@PathParam("mediaId") UUID mediaId) {
        var consent = publicationConsentService.revoke(mediaId, requireCurrentUser(null));
        return Response.ok(java.util.Map.of(
                "consentId", consent.getId(), "status", consent.getStatus(), "consentType", consent.getConsentType())).build();
    }

    @DELETE
    @Path("/media/{mediaId}")
    @RolesAllowed({"PLAYER", "CREATOR", "ADMIN"})
    public Response deleteMedia(@PathParam("mediaId") UUID mediaId, @QueryParam("userId") UUID userId) {
        UUID currentUserId = requireCurrentUser(userId);
        mediaService.deleteMedia(currentUserId, mediaId);
        return Response.noContent().build();
    }

    private UUID requireCurrentUser(UUID requestedUserId) {
        UUID currentUserId = securityService.getCurrentUserId();
        if (currentUserId == null) throw new NotAuthorizedException("Authentication required");
        if (requestedUserId != null && !requestedUserId.equals(currentUserId)) {
            throw new ForbiddenException("The supplied user ID does not match the authenticated account");
        }
        return currentUserId;
    }

    private UUID parseOptionalUserId(String value) {
        if (value == null || value.isBlank()) return null;
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException e) {
            throw new BadRequestException("Invalid userId");
        }
    }
}
