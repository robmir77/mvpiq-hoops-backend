package com.mvpiq.resource;

import com.mvpiq.dto.PlayerDTO;
import com.mvpiq.enums.UserRole;
import com.mvpiq.model.Player;
import com.mvpiq.repositories.PlayerRepository;
import com.mvpiq.security.RoleBasedSecurityService;
import com.mvpiq.service.SupabaseStorageService;
import com.mvpiq.service.PlayerPositionService;
import io.quarkus.security.Authenticated;
import jakarta.annotation.security.RolesAllowed;
import jakarta.enterprise.context.RequestScoped;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import jakarta.ws.rs.*;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.util.Map;
import java.time.LocalDate;
import java.util.UUID;

@Path("/api")
@RequestScoped
@Authenticated
public class PlayerResource {

    @Inject
    PlayerRepository playerRepository;

    @Inject
    SupabaseStorageService supabaseStorageService;

    @Inject
    RoleBasedSecurityService securityService;

    @Inject
    PlayerPositionService playerPositionService;

    @PUT
    @Path("/players/{playerId}/profile-image")
    @Consumes(MediaType.MULTIPART_FORM_DATA)
    @Produces(MediaType.APPLICATION_JSON)
    @Transactional
    @RolesAllowed({"PLAYER", "ADMIN"})
    public Response uploadProfileImageMultipart(
            @PathParam("playerId") UUID playerId,
            @org.jboss.resteasy.annotations.providers.multipart.MultipartForm ProfileImageForm form) {
        requireOwnerOrAdmin(playerId);
        Player player = playerRepository.findById(playerId);
        if (player == null) return Response.status(Response.Status.NOT_FOUND)
                .entity("{\"error\": \"Player not found\"}").build();

        try {
            if (form == null || form.file == null) return Response.status(Response.Status.BAD_REQUEST)
                    .entity("{\"error\": \"No file provided\"}").build();

            String fileName = form.fileName != null ? form.fileName : "profile.jpg";
            String ext = getFileExtension(fileName);
            String contentType = getContentType(fileName);
            java.nio.file.Path tempPath = Files.createTempFile("profile-image-", ext);
            File tempFile = tempPath.toFile();
            Files.copy(form.file, tempPath, java.nio.file.StandardCopyOption.REPLACE_EXISTING);

            String path = player.getUsername() + "/profile-" + System.currentTimeMillis() + ext;
            String imageUrl = supabaseStorageService.uploadProfileImage(tempFile, path, contentType);
            player.setAvatarUrl(imageUrl);
            playerRepository.persist(player);
            Files.deleteIfExists(tempPath);
            return Response.ok("{\"avatarUrl\": \"" + imageUrl + "\"}").build();
        } catch (IOException e) {
            return Response.status(Response.Status.INTERNAL_SERVER_ERROR)
                    .entity("{\"error\": \"Failed to process image\"}").build();
        } catch (Exception e) {
            return Response.status(Response.Status.INTERNAL_SERVER_ERROR)
                    .entity("{\"error\": \"Upload failed\"}").build();
        }
    }

    @PUT
    @Path("/players/{playerId}/profile-image")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    @Transactional
    @RolesAllowed({"PLAYER", "ADMIN"})
    public Response uploadProfileImageJson(@PathParam("playerId") UUID playerId, Map<String, Object> body) {
        requireOwnerOrAdmin(playerId);
        Player player = playerRepository.findById(playerId);
        if (player == null) return Response.status(Response.Status.NOT_FOUND)
                .entity("{\"error\": \"Player not found\"}").build();

        String avatarUrl = body != null ? (String) body.get("avatarUrl") : null;
        if (avatarUrl == null) return Response.status(Response.Status.BAD_REQUEST)
                .entity("{\"error\": \"avatarUrl is required\"}").build();

        player.setAvatarUrl(avatarUrl);
        playerRepository.persist(player);
        return Response.ok("{\"avatarUrl\": \"" + avatarUrl + "\"}").build();
    }

    @GET
    @Path("/players/{playerId}")
    @Produces(MediaType.APPLICATION_JSON)
    public Response getPlayer(@PathParam("playerId") UUID playerId) {
        Player player = playerRepository.findById(playerId);
        if (player == null) return Response.status(Response.Status.NOT_FOUND).build();

        boolean ownerOrAdmin = securityService.isOwner(playerId) || securityService.hasRole(UserRole.ADMIN);
        if (!ownerOrAdmin && !Boolean.TRUE.equals(player.getPublicProfile())) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        PlayerDTO profile = ownerOrAdmin
                ? PlayerDTO.fromEntity(player)
                : PlayerDTO.fromPublicEntity(player);
        return Response.ok(profile).build();
    }

    @PUT
    @Path("/players/{playerId}")
    @Produces(MediaType.APPLICATION_JSON)
    @Transactional
    @RolesAllowed({"PLAYER", "ADMIN"})
    public Response updatePlayer(@PathParam("playerId") UUID playerId, PlayerDTO dto) {
        requireOwnerOrAdmin(playerId);
        if (dto == null) throw new BadRequestException("Player profile body is required");
        Player player = playerRepository.findById(playerId);
        if (player == null) return Response.status(Response.Status.NOT_FOUND).build();
        if (dto.getBirthDate() != null && dto.getBirthDate().isAfter(LocalDate.now())) {
            throw new BadRequestException("birthDate cannot be in the future");
        }
        dto.updateEntity(player);
        if (dto.getMainPositionId() != null || dto.getSecondaryPositionIds() != null) {
            playerPositionService.updatePositions(player, dto.getMainPositionId(), dto.getSecondaryPositionIds());
        }
        playerRepository.persist(player);
        return Response.ok(PlayerDTO.fromEntity(player)).build();
    }

    private void requireOwnerOrAdmin(UUID playerId) {
        if (!securityService.isOwner(playerId) && !securityService.hasRole(UserRole.ADMIN)) {
            throw new ForbiddenException("You can only update your own player profile");
        }
    }

    private String getFileExtension(String filename) {
        if (filename == null || !filename.contains(".")) return ".jpg";
        return filename.substring(filename.lastIndexOf("."));
    }

    private String getContentType(String filename) {
        if (filename == null) return "image/jpeg";
        return switch (getFileExtension(filename).toLowerCase()) {
            case ".png" -> "image/png";
            case ".gif" -> "image/gif";
            case ".webp" -> "image/webp";
            default -> "image/jpeg";
        };
    }

    public static class ProfileImageForm {
        @org.jboss.resteasy.annotations.jaxrs.FormParam("file")
        @org.jboss.resteasy.annotations.providers.multipart.PartType("application/octet-stream")
        public InputStream file;

        @org.jboss.resteasy.annotations.jaxrs.FormParam("fileName")
        @org.jboss.resteasy.annotations.providers.multipart.PartType("text/plain")
        public String fileName;
    }
}
