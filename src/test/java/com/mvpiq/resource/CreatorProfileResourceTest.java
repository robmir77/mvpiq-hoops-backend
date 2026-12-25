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
import io.quarkus.hibernate.orm.panache.PanacheQuery;
import jakarta.ws.rs.ForbiddenException;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Response;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class CreatorProfileResourceTest {

    @Test
    void creatorWithoutProfileReceivesPrivateEmptyProfile() {
        UUID userId = UUID.randomUUID();
        CreatorProfileResource resource = resourceFor(userId);
        when(resource.profileRepository.findByUserId(userId)).thenReturn(Optional.empty());

        Response response = resource.getMyProfile();

        assertEquals(Response.Status.OK.getStatusCode(), response.getStatus());
        verify(resource.profileRepository).findByUserId(userId);
    }

    @Test
    void creatorCanCreateOwnProfileWithPrivateVisibilityAndNormalizedFields() {
        UUID userId = UUID.randomUUID();
        CreatorProfileResource resource = resourceFor(userId);
        User user = new User();
        user.setId(userId);
        user.setStatus("ACTIVE");
        when(resource.userRepository.findById(userId)).thenReturn(user);
        when(resource.profileRepository.findByUserId(userId)).thenReturn(Optional.empty());

        CreatorProfileResource.ProfileInput input = new CreatorProfileResource.ProfileInput();
        input.setHeadline("  Video creator  ");
        input.setOrganizationName(" Academy ");
        input.setWebsiteUrl("https://example.com/portfolio");
        input.setContentCategories(List.of("BASKETBALL_TUTORIALS", "GAME_HIGHLIGHTS"));
        input.setLanguages(List.of("Italiano", "English"));

        Response response = resource.saveMyProfile(input);

        assertEquals(Response.Status.OK.getStatusCode(), response.getStatus());
        org.mockito.ArgumentCaptor<CreatorProfile> captor = org.mockito.ArgumentCaptor.forClass(CreatorProfile.class);
        verify(resource.profileRepository).persist(captor.capture());
        CreatorProfile saved = captor.getValue();
        assertSame(user, saved.getUser());
        assertEquals("Video creator", saved.getHeadline());
        assertEquals("Academy", saved.getOrganizationName());
        assertEquals("https://example.com/portfolio", saved.getWebsiteUrl());
        assertEquals("PRIVATE", saved.getVisibility());
        assertEquals(List.of("BASKETBALL_TUTORIALS", "GAME_HIGHLIGHTS"), saved.getContentCategories());
        assertEquals(List.of("Italiano", "English"), saved.getLanguages());
    }

    @Test
    void creatorRoleWithoutActiveAssignmentIsRejectedBeforeRepositoryAccess() {
        UUID userId = UUID.randomUUID();
        CreatorProfileResource resource = resourceFor(userId);
        when(resource.securityService.hasAssignedRole(UserRole.CREATOR)).thenReturn(false);

        assertThrows(ForbiddenException.class, resource::getMyProfile);
        verifyNoInteractions(resource.profileRepository, resource.userRepository);
    }

    @Test
    void invalidCategoryAndUnsafeWebsiteAreRejectedBeforeUserLookup() {
        UUID userId = UUID.randomUUID();
        CreatorProfileResource resource = resourceFor(userId);
        CreatorProfileResource.ProfileInput invalidCategory = new CreatorProfileResource.ProfileInput();
        invalidCategory.setContentCategories(List.of("CERTIFIED_EXPERT"));
        assertThrows(WebApplicationException.class, () -> resource.saveMyProfile(invalidCategory));

        CreatorProfileResource.ProfileInput invalidWebsite = new CreatorProfileResource.ProfileInput();
        invalidWebsite.setWebsiteUrl("javascript:alert(1)");
        assertThrows(WebApplicationException.class, () -> resource.saveMyProfile(invalidWebsite));
        verifyNoInteractions(resource.userRepository, resource.profileRepository);
    }

    @Test
    @SuppressWarnings("unchecked")
    void privateCreatorProfileIsNotReturnedByPublicEndpoint() {
        UUID userId = UUID.randomUUID();
        CreatorProfileResource resource = resourceFor(userId);
        PanacheQuery<CreatorProfile> query = mock(PanacheQuery.class);
        when(resource.profileRepository.find(anyString(), any(Object[].class))).thenReturn(query);
        when(query.firstResultOptional()).thenReturn(Optional.empty());

        Response response = resource.getPublicProfile(userId);

        assertEquals(Response.Status.NOT_FOUND.getStatusCode(), response.getStatus());
    }

    @Test
    @SuppressWarnings("unchecked")
    void publicProfileUsesAllowlistedFieldsAndOnlyPublicPortfolio() {
        UUID userId = UUID.randomUUID();
        CreatorProfileResource resource = resourceFor(userId);
        User user = new User();
        user.setId(userId);
        user.setDisplayName("Creator Test");
        CreatorProfile profile = new CreatorProfile();
        profile.setUser(user);
        profile.setHeadline("Basketball video creator");
        profile.setVisibility("PUBLIC");
        profile.setContentCategories(List.of("BASKETBALL_TUTORIALS"));
        PanacheQuery<CreatorProfile> query = mock(PanacheQuery.class);
        when(resource.profileRepository.find(anyString(), any(Object[].class))).thenReturn(query);
        when(query.firstResultOptional()).thenReturn(Optional.of(profile));
        PanacheQuery<User> userQuery = mock(PanacheQuery.class);
        when(resource.userRepository.find(anyString(), any(Object[].class))).thenReturn(userQuery);
        when(userQuery.firstResultOptional()).thenReturn(Optional.of(user));
        when(resource.mediaService.getVideosByAthlete(userId, null)).thenReturn(List.of(MediaAssetDTO.builder().title("Public drill").build()));

        Response response = resource.getPublicProfile(userId);

        assertEquals(Response.Status.OK.getStatusCode(), response.getStatus());
        ApiResponse<?> envelope = (ApiResponse<?>) response.getEntity();
        @SuppressWarnings("unchecked")
        Map<String, Object> data = (Map<String, Object>) envelope.getData();
        assertEquals("Creator Test", data.get("displayName"));
        assertEquals(1, ((List<?>) data.get("portfolio")).size());
        assertFalse(data.containsKey("email"));
        assertFalse(data.containsKey("revenueShare"));
        assertFalse(data.containsKey("certDocUrl"));
        assertFalse(data.containsKey("verifiedBy"));
    }

    private CreatorProfileResource resourceFor(UUID userId) {
        CreatorProfileResource resource = new CreatorProfileResource();
        resource.profileRepository = mock(CreatorProfileRepository.class);
        resource.userRepository = mock(UserRepository.class);
        resource.securityService = mock(RoleBasedSecurityService.class);
        resource.mediaService = mock(MediaService.class);
        when(resource.securityService.getCurrentUserId()).thenReturn(userId);
        when(resource.securityService.hasRole(UserRole.CREATOR)).thenReturn(true);
        when(resource.securityService.hasAssignedRole(UserRole.CREATOR)).thenReturn(true);
        return resource;
    }
}
