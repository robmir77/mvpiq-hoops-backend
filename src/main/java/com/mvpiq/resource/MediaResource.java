package com.mvpiq.resource;

import com.mvpiq.dto.MediaAssetDTO;
import com.mvpiq.dto.MediaUpdateRequestDTO;
import com.mvpiq.dto.VideoUploadFormDTO;
import com.mvpiq.service.MediaService;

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

    @GET
    @Path("/videos/{athleteId}")
    @Produces(MediaType.APPLICATION_JSON)
    public Response getVideos(@PathParam("athleteId") UUID athleteId,
                              @QueryParam("requesterId") UUID requesterId) {

        List<MediaAssetDTO> videos =
                mediaService.getVideosByAthlete(athleteId, requesterId);

        return Response.ok(videos).build();
    }

    @GET
    @Path("/media/public")
    @Produces(MediaType.APPLICATION_JSON)
    public Response getPublicMedia() {
        return Response.ok(mediaService.getPublicVideos()).build();
    }

    @POST
    @Path("/videos/upload")
    @Consumes(MediaType.MULTIPART_FORM_DATA)
    @Produces(MediaType.APPLICATION_JSON)
    public Response uploadVideo(@MultipartForm VideoUploadFormDTO form) {

        System.out.println("🎥 UPLOAD ENDPOINT HIT");

        MediaAssetDTO saved =
                mediaService.uploadVideo(form.file, UUID.fromString(form.userId), form.title, form.description, form.visibility, form.contentType);

        return Response.ok(saved).build();
    }

    @PUT
    @Path("/media/{mediaId}")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    public Response updateMedia(@PathParam("mediaId") UUID mediaId,
                                @QueryParam("userId") UUID userId,
                                MediaUpdateRequestDTO request) {
        return Response.ok(mediaService.updateMedia(userId, mediaId,
                request.getTitle(), request.getDescription(), request.getVisibility())).build();
    }

    @DELETE
    @Path("/media/{mediaId}")
    public Response deleteMedia(@PathParam("mediaId") UUID mediaId, @QueryParam("userId") UUID userId) {
        mediaService.deleteMedia(userId, mediaId);
        return Response.noContent().build();
    }
}