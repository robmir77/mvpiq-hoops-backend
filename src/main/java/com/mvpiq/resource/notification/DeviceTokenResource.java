package com.mvpiq.resource.notification;

import com.mvpiq.dto.ApiResponse;
import com.mvpiq.dto.notification.DeviceTokenDTO;
import com.mvpiq.enums.DevicePlatform;
import com.mvpiq.model.DeviceToken;
import com.mvpiq.model.User;
import com.mvpiq.repositories.DeviceTokenRepository;
import com.mvpiq.security.RoleBasedSecurityService;
import jakarta.annotation.security.RolesAllowed;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import jakarta.ws.rs.*;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import lombok.extern.slf4j.Slf4j;

import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

@Path("/api/device-tokens")
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
@RolesAllowed({"PLAYER", "TRAINER", "SCOUT", "CREATOR", "ADMIN"})
@Slf4j
public class DeviceTokenResource {

    @Inject
    DeviceTokenRepository deviceTokenRepository;

    @Inject
    RoleBasedSecurityService securityService;

    @POST
    @Path("/register")
    @Transactional
    public Response registerDeviceToken(DeviceTokenDTO tokenDTO) {
        UUID currentUserId = requireCurrentUser(null);
        try {
            if (tokenDTO == null || tokenDTO.getToken() == null || tokenDTO.getToken().isBlank()
                    || tokenDTO.getPlatform() == null) {
                throw new BadRequestException("Device token and platform are required");
            }
            if (tokenDTO.getUserId() != null && !currentUserId.equals(tokenDTO.getUserId())) {
                throw new ForbiddenException("The supplied user ID does not match the authenticated account");
            }
            // A live token cannot be reassigned to another account. Logout must deactivate it first.
            DeviceToken existingToken = deviceTokenRepository.findByToken(tokenDTO.getToken());
            if (existingToken != null && Boolean.TRUE.equals(existingToken.getIsActive())
                    && existingToken.getUser() != null
                    && !currentUserId.equals(existingToken.getUser().getId())) {
                throw new ForbiddenException("This device token is already assigned to another account");
            }
            
            if (existingToken != null) {
                // Update existing token
                existingToken.setUser(User.builder().id(currentUserId).build());
                existingToken.setIsActive(true);
                existingToken.setLastUsedAt(java.time.OffsetDateTime.now());
                existingToken.setAppVersion(tokenDTO.getAppVersion());
                deviceTokenRepository.persist(existingToken);
                
                log.info("Updated device token for authenticated user");
                return Response.ok(ApiResponse.success(DeviceTokenDTO.fromEntity(existingToken), "Token updated successfully"))
                        .build();
            }

            // Create new token
            DeviceToken deviceToken = DeviceToken.builder()
                    .user(User.builder().id(currentUserId).build())
                    .token(tokenDTO.getToken())
                    .platform(tokenDTO.getPlatform())
                    .deviceId(tokenDTO.getDeviceId())
                    .appVersion(tokenDTO.getAppVersion())
                    .isActive(true)
                    .build();

            deviceTokenRepository.persist(deviceToken);
            
            log.info("Registered device token for authenticated user");
            return Response.status(Response.Status.CREATED)
                    .entity(ApiResponse.success(DeviceTokenDTO.fromEntity(deviceToken), "Token registered successfully"))
                    .build();

        } catch (ForbiddenException | BadRequestException e) {
            throw e;
        } catch (Exception e) {
            log.error("Error registering device token", e);
            return Response.status(Response.Status.INTERNAL_SERVER_ERROR)
                    .entity(ApiResponse.error("Failed to register device token: " + e.getMessage()))
                    .build();
        }
    }

    @GET
    @Path("/user/{userId}")
    public Response getUserDeviceTokens(@PathParam("userId") UUID userId,
                                     @QueryParam("platform") DevicePlatform platform) {
        userId = requireCurrentUser(userId);
        try {
            List<DeviceToken> tokens;

            if (platform != null) {
                tokens = deviceTokenRepository.findByUserIdAndPlatform(userId, platform);
            } else {
                tokens = deviceTokenRepository.findByUserId(userId);
            }

            List<DeviceTokenDTO> tokenDTOs = tokens.stream()
                    .map(DeviceTokenDTO::fromEntity)
                    .collect(Collectors.toList());

            return Response.ok(ApiResponse.success(tokenDTOs, "Device tokens retrieved successfully"))
                    .build();

        } catch (Exception e) {
            log.error("Error retrieving device tokens for user: {}", userId, e);
            return Response.status(Response.Status.INTERNAL_SERVER_ERROR)
                    .entity(ApiResponse.error("Failed to retrieve device tokens: " + e.getMessage()))
                    .build();
        }
    }

    @PUT
    @Path("/deactivate")
    @Transactional
    public Response deactivateDeviceToken(@QueryParam("token") String token) {
        UUID currentUserId = requireCurrentUser(null);
        try {
            if (token == null || token.trim().isEmpty()) {
                return Response.status(Response.Status.BAD_REQUEST)
                        .entity(ApiResponse.error("Token parameter is required"))
                        .build();
            }

            DeviceToken deviceToken = deviceTokenRepository.findByToken(token);

            if (deviceToken == null || deviceToken.getUser() == null
                    || !currentUserId.equals(deviceToken.getUser().getId())) {
                return Response.status(Response.Status.NOT_FOUND)
                        .entity(ApiResponse.error("Device token not found"))
                        .build();
            }

            deviceToken.deactivate();
            deviceTokenRepository.persist(deviceToken);
            
            log.info("Deactivated device token owned by authenticated user");
            return Response.ok(ApiResponse.success(null, "Device token deactivated successfully"))
                    .build();

        } catch (Exception e) {
            log.error("Error deactivating device token", e);
            return Response.status(Response.Status.INTERNAL_SERVER_ERROR)
                    .entity(ApiResponse.error("Failed to deactivate device token: " + e.getMessage()))
                    .build();
        }
    }

    @PUT
    @Path("/user/{userId}/deactivate-all")
    @Transactional
    public Response deactivateAllUserTokens(@PathParam("userId") UUID userId) {
        userId = requireCurrentUser(userId);
        try {
            deviceTokenRepository.deactivateByUserId(userId);
            
            log.info("Deactivated all device tokens for user: {}", userId);
            return Response.ok(ApiResponse.success(null, "All device tokens deactivated successfully"))
                    .build();

        } catch (Exception e) {
            log.error("Error deactivating all device tokens for user: {}", userId, e);
            return Response.status(Response.Status.INTERNAL_SERVER_ERROR)
                    .entity(ApiResponse.error("Failed to deactivate all device tokens: " + e.getMessage()))
                    .build();
        }
    }

    @PUT
    @Path("/device/{deviceId}/deactivate")
    @Transactional
    public Response deactivateDeviceByDeviceId(@PathParam("deviceId") String deviceId) {
        UUID currentUserId = requireCurrentUser(null);
        try {
            deviceTokenRepository.deactivateByDeviceIdAndUserId(deviceId, currentUserId);
            
            log.info("Deactivated device tokens for device ID: {}", deviceId);
            return Response.ok(ApiResponse.success(null, "Device tokens deactivated successfully"))
                    .build();

        } catch (Exception e) {
            log.error("Error deactivating device tokens for device ID: {}", deviceId, e);
            return Response.status(Response.Status.INTERNAL_SERVER_ERROR)
                    .entity(ApiResponse.error("Failed to deactivate device tokens: " + e.getMessage()))
                    .build();
        }
    }

    @DELETE
    @Path("/cleanup")
    @RolesAllowed("ADMIN")
    @Transactional
    public Response cleanupInactiveTokens() {
        try {
            deviceTokenRepository.deleteInactiveTokens();
            
            log.info("Cleaned up inactive device tokens");
            return Response.ok(ApiResponse.success(null, "Inactive tokens cleaned up successfully"))
                    .build();

        } catch (Exception e) {
            log.error("Error cleaning up inactive tokens", e);
            return Response.status(Response.Status.INTERNAL_SERVER_ERROR)
                    .entity(ApiResponse.error("Failed to cleanup inactive tokens: " + e.getMessage()))
                    .build();
        }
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
