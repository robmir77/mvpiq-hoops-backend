package com.mvpiq.resource;

import com.mvpiq.dto.UserDTO;
import com.mvpiq.enums.UserRole;
import com.mvpiq.model.User;
import com.mvpiq.model.UserActivityLog;
import com.mvpiq.repositories.UserActivityLogRepository;
import com.mvpiq.repositories.UserRepository;
import com.mvpiq.security.RoleBasedSecurityService;
import io.quarkus.security.Authenticated;
import jakarta.enterprise.context.RequestScoped;
import jakarta.inject.Inject;
import jakarta.ws.rs.*;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import java.time.OffsetDateTime;
import java.util.*;
import java.util.stream.Collectors;

@Path("/api")
@RequestScoped
@Authenticated
public class UserResource {

    @Inject
    UserRepository userRepository;

    @Inject
    UserActivityLogRepository activityLogRepository;

    @Inject
    RoleBasedSecurityService securityService;

    @GET
    @Path("/users/me/{userId}")
    @Produces(MediaType.APPLICATION_JSON)
    public Response getCurrentUser(@PathParam("userId") UUID userId) {
        if (!securityService.isOwner(userId) && !securityService.hasRole(UserRole.ADMIN)) {
            throw new ForbiddenException("You can only access your own account");
        }
        return userRepository.findByIdOptional(userId)
                .map(UserDTO::fromEntity)
                .map(dto -> Response.ok(dto).build())
                .orElse(Response.status(Response.Status.NOT_FOUND).entity("User not found").build());
    }

    @GET
    @Path("/users/search")
    @Produces(MediaType.APPLICATION_JSON)
    public Response searchUsers(@QueryParam("q") String query) {
        if (query == null || query.trim().length() < 2) {
            return Response.status(Response.Status.BAD_REQUEST)
                    .entity("Query must be at least 2 characters").build();
        }

        String q = "%" + query.trim().toLowerCase() + "%";
        List<User> users = userRepository
                .find("(lower(username) like ?1 or lower(displayName) like ?1) and publicProfile = true and deletedAt is null and status = 'ACTIVE'", q)
                .page(0, 20).list();

        List<SearchUserDTO> results = users.stream()
                .map(u -> SearchUserDTO.builder()
                        .id(u.getId())
                        .username(u.getUsername())
                        .displayName(u.getDisplayName())
                        .avatarUrl(u.getAvatarUrl())
                        .build())
                .collect(Collectors.toList());
        return Response.ok(results).build();
    }

    @GET
    @Path("/users/online")
    @Produces(MediaType.APPLICATION_JSON)
    public Response getOnlineUsers(@QueryParam("minutesAgo") @DefaultValue("15") Integer minutesAgo) {
        if (!securityService.hasRole(UserRole.ADMIN)) {
            return Response.status(Response.Status.FORBIDDEN).build();
        }

        List<UserActivityLog> recentActivities = activityLogRepository.findUniqueUsersWithRecentActivity(minutesAgo);
        Map<UUID, UserActivityLog> latestActivityByUser = new HashMap<>();
        for (UserActivityLog activity : recentActivities) {
            UserActivityLog existing = latestActivityByUser.get(activity.getUserId());
            if (existing == null || activity.getCreatedAt().isAfter(existing.getCreatedAt())) {
                latestActivityByUser.put(activity.getUserId(), activity);
            }
        }

        List<OnlineUserDTO> onlineUsers = latestActivityByUser.entrySet().stream()
                .map(entry -> {
                    UUID userId = entry.getKey();
                    UserActivityLog latestActivity = entry.getValue();
                    User user = userRepository.findById(userId);
                    if (user == null) return null;
                    return OnlineUserDTO.builder()
                            .userId(user.getId())
                            .username(user.getUsername())
                            .email(user.getEmail())
                            .displayName(user.getDisplayName())
                            .avatarUrl(user.getAvatarUrl())
                            .lastActivityAt(latestActivity.getCreatedAt())
                            .activityType(latestActivity.getActivityType())
                            .build();
                })
                .filter(Objects::nonNull)
                .sorted(Comparator.comparing(OnlineUserDTO::getLastActivityAt).reversed())
                .collect(Collectors.toList());
        return Response.ok(onlineUsers).build();
    }

    @lombok.Builder @lombok.Data
    public static class SearchUserDTO {
        private UUID id;
        private String username;
        private String displayName;
        private String avatarUrl;
    }

    @lombok.Builder @lombok.Data
    public static class OnlineUserDTO {
        private UUID userId;
        private String username;
        private String email;
        private String displayName;
        private String avatarUrl;
        private OffsetDateTime lastActivityAt;
        private String activityType;
    }
}
