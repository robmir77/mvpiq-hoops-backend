package com.mvpiq.resource;

import com.mvpiq.dto.ApiResponse;
import com.mvpiq.dto.MediaAssetDTO;
import com.mvpiq.enums.UserRole;
import com.mvpiq.model.CreatorProfile;
import com.mvpiq.model.User;
import com.mvpiq.repositories.CreatorProfileRepository;
import com.mvpiq.repositories.UserRepository;
import com.mvpiq.security.RoleBasedSecurityService;
import com.mvpiq.service.MediaService;
import io.quarkus.security.Authenticated;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import jakarta.ws.rs.*;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.net.URI;
import java.util.*;

@Path("/api/creator/profile")
@Authenticated
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
public class CreatorProfileResource {
    private static final Set<String> ALLOWED_CATEGORIES = Set.of(
            "BASKETBALL_TUTORIALS", "SKILL_DEVELOPMENT", "TACTICAL_ANALYSIS",
            "TRAINING_DRILLS", "GAME_HIGHLIGHTS", "SPORTS_EDUCATION",
            "INTERVIEWS", "NEWS", "GENERAL"
    );

    @Inject CreatorProfileRepository profileRepository;
    @Inject UserRepository userRepository;
    @Inject RoleBasedSecurityService securityService;
    @Inject MediaService mediaService;

    @GET
    @Path("/me")
    @Transactional
    public Response getMyProfile() {
        UUID userId = requireCreator();
        return profileRepository.findByUserId(userId)
                .map(profile -> Response.ok(ApiResponse.success(toDto(profile), "Creator profile retrieved")).build())
                .orElseGet(() -> Response.ok(ApiResponse.success(emptyDto(userId), "Creator profile not created yet")).build());
    }

    @PUT
    @Path("/me")
    @Transactional
    public Response saveMyProfile(ProfileInput input) {
        UUID userId = requireCreator();
        validate(input);

        User user = userRepository.findById(userId);
        if (user == null || user.getDeletedAt() != null || !"ACTIVE".equals(user.getStatus())) {
            throw new NotFoundException("Active creator account not found");
        }

        CreatorProfile profile = profileRepository.findByUserId(userId).orElseGet(() -> {
            CreatorProfile created = new CreatorProfile();
            created.setUser(user);
            return created;
        });

        profile.setHeadline(trimToNull(input.getHeadline()));
        profile.setBio(trimToNull(input.getBio()));
        profile.setOrganizationName(trimToNull(input.getOrganizationName()));
        profile.setWebsiteUrl(normalizeWebsite(input.getWebsiteUrl()));
        profile.setContentCategories(normalizeCodes(input.getContentCategories()));
        profile.setLanguages(normalizeLabels(input.getLanguages()));
        profile.setVisibility(input.getVisibility() == null
                ? (profile.getVisibility() == null ? "PRIVATE" : profile.getVisibility())
                : input.getVisibility().trim().toUpperCase(Locale.ROOT));

        if (profile.getId() == null) profileRepository.persist(profile);
        return Response.ok(ApiResponse.success(toDto(profile), "Creator profile saved")).build();
    }

    @GET
    @Path("/public/{creatorId}")
    @Transactional
    public Response getPublicProfile(@PathParam("creatorId") UUID creatorId) {
        Optional<CreatorProfile> result = profileRepository.find(
                "user.id = ?1 and visibility = 'PUBLIC' and user.deletedAt is null and user.status = 'ACTIVE'",
                creatorId).firstResultOptional();

        return result.filter(profile -> hasCreatorRole(profile.getUser().getId()))
                .map(profile -> Response.ok(ApiResponse.success(toPublicDto(profile), "Public creator profile retrieved")).build())
                .orElseGet(() -> Response.status(Response.Status.NOT_FOUND)
                        .entity(ApiResponse.error("Public creator profile not found")).build());
    }

    private UUID requireCreator() {
        UUID userId = securityService.getCurrentUserId();
        if (userId == null) throw new NotAuthorizedException("Authentication required");
        if (!securityService.hasRole(UserRole.CREATOR)) throw new ForbiddenException("Creator role required");
        if (!securityService.hasAssignedRole(UserRole.CREATOR)) throw new ForbiddenException("Creator role assignment is not active");
        return userId;
    }

    private boolean hasCreatorRole(UUID userId) {
        return userRepository.find(
                "id = ?1 and id in (select assignment.user.id from UserRoleAssignment assignment where assignment.role.code = 'CREATOR')",
                userId).firstResultOptional().isPresent();
    }

    private void validate(ProfileInput input) {
        if (input == null) throw new BadRequestException("Profile body is required");
        checkLength(input.getHeadline(), 120, "headline");
        checkLength(input.getBio(), 4000, "bio");
        checkLength(input.getOrganizationName(), 160, "organizationName");
        checkLength(input.getWebsiteUrl(), 500, "websiteUrl");
        normalizeWebsite(input.getWebsiteUrl());
        validateList(input.getContentCategories(), ALLOWED_CATEGORIES, "contentCategories");
        validateList(input.getLanguages(), null, "languages");
        if (input.getVisibility() != null
                && !Set.of("PRIVATE", "PUBLIC").contains(input.getVisibility().trim().toUpperCase(Locale.ROOT))) {
            throw new BadRequestException("visibility must be PRIVATE or PUBLIC");
        }
    }

    private void validateList(List<String> values, Set<String> allowed, String field) {
        if (values == null) return;
        int max = "languages".equals(field) ? 8 : 12;
        if (values.size() > max) throw new BadRequestException(field + " accepts at most " + max + " values");
        for (String value : values) {
            if (value == null || value.isBlank() || value.trim().length() > 60) {
                throw new BadRequestException("Invalid value in " + field);
            }
            if (allowed != null && !allowed.contains(value.trim().toUpperCase(Locale.ROOT))) {
                throw new BadRequestException("One or more creator content categories are invalid");
            }
        }
    }

    private String normalizeWebsite(String value) {
        if (value == null || value.isBlank()) return null;
        try {
            URI uri = URI.create(value.trim());
            if (!Set.of("https", "http").contains(uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT))
                    || uri.getHost() == null || uri.getUserInfo() != null) {
                throw new IllegalArgumentException();
            }
            return uri.toASCIIString();
        } catch (IllegalArgumentException ex) {
            throw new BadRequestException("websiteUrl must be a valid HTTP or HTTPS URL");
        }
    }

    private List<String> normalizeCodes(List<String> values) {
        if (values == null) return new ArrayList<>();
        return values.stream().map(String::trim).map(value -> value.toUpperCase(Locale.ROOT)).distinct().toList();
    }

    private List<String> normalizeLabels(List<String> values) {
        if (values == null) return new ArrayList<>();
        Map<String, String> unique = new LinkedHashMap<>();
        values.stream().map(String::trim).forEach(value ->
                unique.putIfAbsent(value.toLowerCase(Locale.ROOT), value));
        return new ArrayList<>(unique.values());
    }

    private void checkLength(String value, int max, String field) {
        if (value != null && value.length() > max) throw new BadRequestException(field + " exceeds " + max + " characters");
    }

    private String trimToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private Map<String, Object> emptyDto(UUID userId) {
        Map<String, Object> dto = new LinkedHashMap<>();
        dto.put("userId", userId);
        dto.put("headline", null);
        dto.put("bio", null);
        dto.put("organizationName", null);
        dto.put("websiteUrl", null);
        dto.put("contentCategories", List.of());
        dto.put("languages", List.of());
        dto.put("visibility", "PRIVATE");
        dto.put("portfolio", List.of());
        return dto;
    }

    private Map<String, Object> toDto(CreatorProfile profile) {
        Map<String, Object> dto = toPublicDto(profile);
        dto.put("visibility", profile.getVisibility());
        dto.put("createdAt", profile.getCreatedAt());
        dto.put("updatedAt", profile.getUpdatedAt());
        return dto;
    }

    private Map<String, Object> toPublicDto(CreatorProfile profile) {
        UUID userId = profile.getUser().getId();
        List<MediaAssetDTO> portfolio = mediaService.getVideosByAthlete(userId, null);
        Map<String, Object> dto = new LinkedHashMap<>();
        dto.put("id", profile.getId());
        dto.put("userId", userId);
        dto.put("displayName", profile.getUser().getDisplayName());
        dto.put("avatarUrl", profile.getUser().getAvatarUrl());
        dto.put("headline", profile.getHeadline());
        dto.put("bio", profile.getBio());
        dto.put("organizationName", profile.getOrganizationName());
        dto.put("websiteUrl", profile.getWebsiteUrl());
        dto.put("contentCategories", profile.getContentCategories() == null ? List.of() : profile.getContentCategories());
        dto.put("languages", profile.getLanguages() == null ? List.of() : profile.getLanguages());
        dto.put("portfolio", portfolio == null ? List.of() : portfolio);
        return dto;
    }

    @Getter @Setter @NoArgsConstructor
    public static class ProfileInput {
        private String headline;
        private String bio;
        private String organizationName;
        private String websiteUrl;
        private List<String> contentCategories;
        private List<String> languages;
        private String visibility;
    }
}
