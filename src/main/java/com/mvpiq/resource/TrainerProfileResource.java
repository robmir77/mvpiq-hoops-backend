package com.mvpiq.resource;

import com.mvpiq.dto.ApiResponse;
import com.mvpiq.enums.UserRole;
import com.mvpiq.model.TrainerProfile;
import com.mvpiq.model.User;
import com.mvpiq.repositories.TrainerProfileRepository;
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
import java.util.stream.Collectors;

@Path("/api/trainer/profile")
@Authenticated
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
public class TrainerProfileResource {
    private static final Set<String> ALLOWED_SPECIALIZATIONS = Set.of(
            "SHOOTING", "BALL_HANDLING", "FOOTWORK", "DEFENSE",
            "PHYSICAL", "MENTAL", "TACTICS", "GENERAL"
    );

    @Inject TrainerProfileRepository profileRepository;
    @Inject UserRepository userRepository;
    @Inject RoleBasedSecurityService securityService;

    @GET
    @Path("/me")
    @Transactional
    public Response getMyProfile() {
        UUID userId = requireTrainer();
        return profileRepository.findByUserId(userId)
                .map(profile -> Response.ok(ApiResponse.success(toDto(profile), "Trainer profile retrieved")).build())
                .orElseGet(() -> Response.ok(ApiResponse.success(emptyDto(userId), "Trainer profile not created yet")).build());
    }

    @PUT
    @Path("/me")
    @Transactional
    public Response saveMyProfile(ProfileInput input) {
        UUID userId = requireTrainer();
        validate(input);

        User user = userRepository.findById(userId);
        if (user == null || user.getDeletedAt() != null || !"ACTIVE".equals(user.getStatus())) {
            throw new NotFoundException("Active trainer account not found");
        }

        TrainerProfile profile = profileRepository.findByUserId(userId).orElseGet(() -> {
            TrainerProfile created = new TrainerProfile();
            created.setUser(user);
            return created;
        });

        profile.setHeadline(trimToNull(input.getHeadline()));
        profile.setBio(trimToNull(input.getBio()));
        profile.setExperienceYears(input.getExperienceYears());
        profile.setSpecializations(input.getSpecializations() == null
                ? new ArrayList<>()
                : input.getSpecializations().stream().distinct().toList());
        profile.setCertificationSummary(trimToNull(input.getCertificationSummary()));
        profile.setMethodology(trimToNull(input.getMethodology()));
        profile.setVisibility(input.getVisibility() == null ? "PRIVATE" : input.getVisibility().trim().toUpperCase(Locale.ROOT));

        if (profile.getId() == null) profileRepository.persist(profile);
        return Response.ok(ApiResponse.success(toDto(profile), "Trainer profile saved")).build();
    }

    @GET
    @Path("/public/{trainerId}")
    @Transactional
    public Response getPublicProfile(@PathParam("trainerId") UUID trainerId) {
        Optional<TrainerProfile> result = profileRepository.find(
                "user.id = ?1 and visibility = 'PUBLIC' and user.deletedAt is null and user.status = 'ACTIVE'",
                trainerId).firstResultOptional();

        return result
                .filter(profile -> hasTrainerRole(profile.getUser().getId()))
                .map(profile -> Response.ok(ApiResponse.success(toPublicDto(profile), "Public trainer profile retrieved")).build())
                .orElseGet(() -> Response.status(Response.Status.NOT_FOUND)
                        .entity(ApiResponse.error("Public trainer profile not found")).build());
    }

    private UUID requireTrainer() {
        UUID userId = securityService.getCurrentUserId();
        if (userId == null) throw new NotAuthorizedException("Authentication required");
        if (!securityService.hasRole(UserRole.TRAINER)) throw new ForbiddenException("Trainer role required");
        if (!securityService.hasAssignedRole(UserRole.TRAINER)) throw new ForbiddenException("Trainer role assignment is not active");
        return userId;
    }

    private boolean hasTrainerRole(UUID userId) {
        return userRepository.find("id = ?1 and id in (select assignment.user.id from UserRoleAssignment assignment where assignment.role.code = 'TRAINER')", userId)
                .firstResultOptional().isPresent();
    }

    private void validate(ProfileInput input) {
        if (input == null) throw new BadRequestException("Profile body is required");
        checkLength(input.getHeadline(), 120, "headline");
        checkLength(input.getBio(), 4000, "bio");
        checkLength(input.getCertificationSummary(), 1000, "certificationSummary");
        checkLength(input.getMethodology(), 2000, "methodology");
        if (input.getExperienceYears() != null && (input.getExperienceYears() < 0 || input.getExperienceYears() > 60)) {
            throw new BadRequestException("experienceYears must be between 0 and 60");
        }
        if (input.getSpecializations() != null) {
            if (input.getSpecializations().size() > ALLOWED_SPECIALIZATIONS.size()
                    || input.getSpecializations().stream().anyMatch(value -> value == null
                    || !ALLOWED_SPECIALIZATIONS.contains(value.trim().toUpperCase(Locale.ROOT)))) {
                throw new BadRequestException("One or more trainer specializations are invalid");
            }
        }
        if (input.getVisibility() != null
                && !Set.of("PRIVATE", "PUBLIC").contains(input.getVisibility().trim().toUpperCase(Locale.ROOT))) {
            throw new BadRequestException("visibility must be PRIVATE or PUBLIC");
        }
    }

    private void checkLength(String value, int max, String field) {
        if (value != null && value.length() > max) throw new BadRequestException(field + " exceeds " + max + " characters");
    }

    private String trimToNull(String value) {
        if (value == null || value.isBlank()) return null;
        return value.trim();
    }

    private Map<String, Object> emptyDto(UUID userId) {
        Map<String, Object> dto = new LinkedHashMap<>();
        dto.put("userId", userId);
        dto.put("headline", null);
        dto.put("bio", null);
        dto.put("experienceYears", null);
        dto.put("specializations", List.of());
        dto.put("certificationSummary", null);
        dto.put("methodology", null);
        dto.put("visibility", "PRIVATE");
        return dto;
    }

    private Map<String, Object> toDto(TrainerProfile profile) {
        Map<String, Object> dto = toPublicDto(profile);
        dto.put("visibility", profile.getVisibility());
        dto.put("createdAt", profile.getCreatedAt());
        dto.put("updatedAt", profile.getUpdatedAt());
        return dto;
    }

    private Map<String, Object> toPublicDto(TrainerProfile profile) {
        Map<String, Object> dto = new LinkedHashMap<>();
        dto.put("id", profile.getId());
        dto.put("userId", profile.getUser().getId());
        dto.put("displayName", profile.getUser().getDisplayName());
        dto.put("avatarUrl", profile.getUser().getAvatarUrl());
        dto.put("headline", profile.getHeadline());
        dto.put("bio", profile.getBio());
        dto.put("experienceYears", profile.getExperienceYears());
        dto.put("specializations", profile.getSpecializations() == null ? List.of() : profile.getSpecializations());
        dto.put("certificationSummary", profile.getCertificationSummary());
        dto.put("methodology", profile.getMethodology());
        return dto;
    }

    @Getter @Setter @NoArgsConstructor
    public static class ProfileInput {
        private String headline;
        private String bio;
        private Integer experienceYears;
        private List<String> specializations;
        private String certificationSummary;
        private String methodology;
        private String visibility;
    }
}
