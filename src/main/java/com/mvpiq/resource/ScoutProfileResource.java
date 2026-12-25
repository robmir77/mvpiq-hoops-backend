package com.mvpiq.resource;

import com.mvpiq.dto.ApiResponse;
import com.mvpiq.enums.UserRole;
import com.mvpiq.model.ScoutProfile;
import com.mvpiq.model.User;
import com.mvpiq.repositories.ScoutProfileRepository;
import com.mvpiq.repositories.UserRepository;
import com.mvpiq.security.RoleBasedSecurityService;
import io.quarkus.security.Authenticated;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import jakarta.ws.rs.*;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.*;

@Path("/api/scout/profile")
@Authenticated
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
public class ScoutProfileResource {
    private static final Set<String> ALLOWED_SPECIALIZATIONS = Set.of(
            "TALENT_IDENTIFICATION", "PLAYER_EVALUATION", "VIDEO_ANALYSIS",
            "TACTICAL_ANALYSIS", "YOUTH_DEVELOPMENT", "RECRUITMENT", "GENERAL"
    );

    @Inject ScoutProfileRepository profileRepository;
    @Inject UserRepository userRepository;
    @Inject RoleBasedSecurityService securityService;

    @GET
    @Path("/me")
    @Transactional
    public Response getMyProfile() {
        UUID userId = requireScout();
        return profileRepository.findByUserId(userId)
                .map(profile -> Response.ok(ApiResponse.success(toDto(profile), "Scout profile retrieved")).build())
                .orElseGet(() -> Response.ok(ApiResponse.success(emptyDto(userId), "Scout profile not created yet")).build());
    }

    @PUT
    @Path("/me")
    @Transactional
    public Response saveMyProfile(ProfileInput input) {
        UUID userId = requireScout();
        validate(input);

        User user = userRepository.findById(userId);
        if (user == null || user.getDeletedAt() != null || !"ACTIVE".equals(user.getStatus())) {
            throw new NotFoundException("Active scout account not found");
        }

        ScoutProfile profile = profileRepository.findByUserId(userId).orElseGet(() -> {
            ScoutProfile created = new ScoutProfile();
            created.setUser(user);
            return created;
        });

        profile.setHeadline(trimToNull(input.getHeadline()));
        profile.setBio(trimToNull(input.getBio()));
        profile.setExperienceYears(input.getExperienceYears());
        profile.setOrganizationName(trimToNull(input.getOrganizationName()));
        profile.setSpecializations(normalizeCodes(input.getSpecializations()));
        profile.setCompetitionLevels(normalizeLabels(input.getCompetitionLevels()));
        profile.setGeographicAreas(normalizeLabels(input.getGeographicAreas()));
        profile.setVisibility(input.getVisibility() == null
                ? (profile.getVisibility() == null ? "PRIVATE" : profile.getVisibility())
                : input.getVisibility().trim().toUpperCase(Locale.ROOT));

        if (profile.getId() == null) profileRepository.persist(profile);
        return Response.ok(ApiResponse.success(toDto(profile), "Scout profile saved")).build();
    }

    @GET
    @Path("/public/{scoutId}")
    @Transactional
    public Response getPublicProfile(@PathParam("scoutId") UUID scoutId) {
        Optional<ScoutProfile> result = profileRepository.find(
                "user.id = ?1 and visibility = 'PUBLIC' and user.deletedAt is null and user.status = 'ACTIVE'",
                scoutId).firstResultOptional();

        return result
                .filter(profile -> hasScoutRole(profile.getUser().getId()))
                .map(profile -> Response.ok(ApiResponse.success(toPublicDto(profile), "Public scout profile retrieved")).build())
                .orElseGet(() -> Response.status(Response.Status.NOT_FOUND)
                        .entity(ApiResponse.error("Public scout profile not found")).build());
    }

    private UUID requireScout() {
        UUID userId = securityService.getCurrentUserId();
        if (userId == null) throw new NotAuthorizedException("Authentication required");
        if (!securityService.hasRole(UserRole.SCOUT)) throw new ForbiddenException("Scout role required");
        if (!securityService.hasAssignedRole(UserRole.SCOUT)) throw new ForbiddenException("Scout role assignment is not active");
        return userId;
    }

    private boolean hasScoutRole(UUID userId) {
        return userRepository.find(
                "id = ?1 and id in (select assignment.user.id from UserRoleAssignment assignment where assignment.role.code = 'SCOUT')",
                userId).firstResultOptional().isPresent();
    }

    private void validate(ProfileInput input) {
        if (input == null) throw new BadRequestException("Profile body is required");
        checkLength(input.getHeadline(), 120, "headline");
        checkLength(input.getBio(), 4000, "bio");
        checkLength(input.getOrganizationName(), 160, "organizationName");
        if (input.getExperienceYears() != null
                && (input.getExperienceYears() < 0 || input.getExperienceYears() > 60)) {
            throw new BadRequestException("experienceYears must be between 0 and 60");
        }
        validateList(input.getSpecializations(), ALLOWED_SPECIALIZATIONS, "specializations");
        validateList(input.getCompetitionLevels(), null, "competitionLevels");
        validateList(input.getGeographicAreas(), null, "geographicAreas");
        if (input.getVisibility() != null
                && !Set.of("PRIVATE", "PUBLIC").contains(input.getVisibility().trim().toUpperCase(Locale.ROOT))) {
            throw new BadRequestException("visibility must be PRIVATE or PUBLIC");
        }
    }

    private void validateList(List<String> values, Set<String> allowed, String field) {
        if (values == null) return;
        if (values.size() > 12) throw new BadRequestException(field + " accepts at most 12 values");
        for (String value : values) {
            if (value == null || value.isBlank() || value.trim().length() > 80) {
                throw new BadRequestException("Invalid value in " + field);
            }
            if (allowed != null && !allowed.contains(value.trim().toUpperCase(Locale.ROOT))) {
                throw new BadRequestException("One or more scout specializations are invalid");
            }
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
        dto.put("experienceYears", null);
        dto.put("organizationName", null);
        dto.put("specializations", List.of());
        dto.put("competitionLevels", List.of());
        dto.put("geographicAreas", List.of());
        dto.put("visibility", "PRIVATE");
        return dto;
    }

    private Map<String, Object> toDto(ScoutProfile profile) {
        Map<String, Object> dto = toPublicDto(profile);
        dto.put("visibility", profile.getVisibility());
        dto.put("createdAt", profile.getCreatedAt());
        dto.put("updatedAt", profile.getUpdatedAt());
        return dto;
    }

    private Map<String, Object> toPublicDto(ScoutProfile profile) {
        Map<String, Object> dto = new LinkedHashMap<>();
        dto.put("id", profile.getId());
        dto.put("userId", profile.getUser().getId());
        dto.put("displayName", profile.getUser().getDisplayName());
        dto.put("avatarUrl", profile.getUser().getAvatarUrl());
        dto.put("headline", profile.getHeadline());
        dto.put("bio", profile.getBio());
        dto.put("experienceYears", profile.getExperienceYears());
        dto.put("organizationName", profile.getOrganizationName());
        dto.put("specializations", profile.getSpecializations() == null ? List.of() : profile.getSpecializations());
        dto.put("competitionLevels", profile.getCompetitionLevels() == null ? List.of() : profile.getCompetitionLevels());
        dto.put("geographicAreas", profile.getGeographicAreas() == null ? List.of() : profile.getGeographicAreas());
        return dto;
    }

    @Getter @Setter @NoArgsConstructor
    public static class ProfileInput {
        private String headline;
        private String bio;
        private Integer experienceYears;
        private String organizationName;
        private List<String> specializations;
        private List<String> competitionLevels;
        private List<String> geographicAreas;
        private String visibility;
    }
}
