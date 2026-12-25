package com.mvpiq.resource;

import com.mvpiq.dto.ApiResponse;
import com.mvpiq.enums.UserRole;
import com.mvpiq.model.ScoutProfile;
import com.mvpiq.model.User;
import com.mvpiq.repositories.ScoutProfileRepository;
import com.mvpiq.repositories.UserRepository;
import com.mvpiq.security.RoleBasedSecurityService;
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

class ScoutProfileResourceTest {

    @Test
    void scoutWithoutProfileReceivesPrivateEmptyProfile() {
        UUID userId = UUID.randomUUID();
        ScoutProfileResource resource = resourceFor(userId);
        when(resource.profileRepository.findByUserId(userId)).thenReturn(Optional.empty());

        Response response = resource.getMyProfile();

        assertEquals(Response.Status.OK.getStatusCode(), response.getStatus());
        verify(resource.profileRepository).findByUserId(userId);
    }

    @Test
    void scoutCanCreateOwnProfileAndDefaultsToPrivateVisibility() {
        UUID userId = UUID.randomUUID();
        ScoutProfileResource resource = resourceFor(userId);
        User user = new User();
        user.setId(userId);
        user.setStatus("ACTIVE");
        when(resource.userRepository.findById(userId)).thenReturn(user);
        when(resource.profileRepository.findByUserId(userId)).thenReturn(Optional.empty());

        ScoutProfileResource.ProfileInput input = new ScoutProfileResource.ProfileInput();
        input.setHeadline("  Scout settore giovanile  ");
        input.setOrganizationName(" Academy ");
        input.setSpecializations(List.of("PLAYER_EVALUATION", "VIDEO_ANALYSIS"));
        input.setCompetitionLevels(List.of("U17", "Serie B"));
        input.setGeographicAreas(List.of("Lombardia", "Nord Italia"));

        Response response = resource.saveMyProfile(input);

        assertEquals(Response.Status.OK.getStatusCode(), response.getStatus());
        org.mockito.ArgumentCaptor<ScoutProfile> captor = org.mockito.ArgumentCaptor.forClass(ScoutProfile.class);
        verify(resource.profileRepository).persist(captor.capture());
        ScoutProfile saved = captor.getValue();
        assertSame(user, saved.getUser());
        assertEquals("Scout settore giovanile", saved.getHeadline());
        assertEquals("Academy", saved.getOrganizationName());
        assertEquals("PRIVATE", saved.getVisibility());
        assertEquals(List.of("PLAYER_EVALUATION", "VIDEO_ANALYSIS"), saved.getSpecializations());
        assertEquals(List.of("U17", "Serie B"), saved.getCompetitionLevels());
        assertEquals(List.of("Lombardia", "Nord Italia"), saved.getGeographicAreas());
    }

    @Test
    void scoutRoleWithoutActiveAssignmentIsRejectedBeforeRepositoryAccess() {
        UUID userId = UUID.randomUUID();
        ScoutProfileResource resource = resourceFor(userId);
        when(resource.securityService.hasAssignedRole(UserRole.SCOUT)).thenReturn(false);

        assertThrows(ForbiddenException.class, resource::getMyProfile);
        verifyNoInteractions(resource.profileRepository, resource.userRepository);
    }

    @Test
    void invalidSpecializationIsRejectedBeforeUserLookup() {
        UUID userId = UUID.randomUUID();
        ScoutProfileResource resource = resourceFor(userId);
        ScoutProfileResource.ProfileInput input = new ScoutProfileResource.ProfileInput();
        input.setSpecializations(List.of("UNVERIFIED_CERTIFICATION"));

        assertThrows(WebApplicationException.class, () -> resource.saveMyProfile(input));
        verifyNoInteractions(resource.userRepository, resource.profileRepository);
    }

    @Test
    @SuppressWarnings("unchecked")
    void privateScoutProfileIsNotReturnedByPublicEndpoint() {
        UUID userId = UUID.randomUUID();
        ScoutProfileResource resource = resourceFor(userId);
        PanacheQuery<ScoutProfile> query = mock(PanacheQuery.class);
        when(resource.profileRepository.find(anyString(), any(Object[].class))).thenReturn(query);
        when(query.firstResultOptional()).thenReturn(Optional.empty());

        Response response = resource.getPublicProfile(userId);

        assertEquals(Response.Status.NOT_FOUND.getStatusCode(), response.getStatus());
    }

    @Test
    @SuppressWarnings("unchecked")
    void publicProfileUsesAllowlistedFieldsOnly() {
        UUID userId = UUID.randomUUID();
        ScoutProfileResource resource = resourceFor(userId);
        User user = new User();
        user.setId(userId);
        user.setDisplayName("Scout Test");
        ScoutProfile profile = new ScoutProfile();
        profile.setUser(user);
        profile.setHeadline("Youth scout");
        profile.setVisibility("PUBLIC");
        profile.setSpecializations(List.of("PLAYER_EVALUATION"));
        PanacheQuery<ScoutProfile> query = mock(PanacheQuery.class);
        when(resource.profileRepository.find(anyString(), any(Object[].class))).thenReturn(query);
        when(query.firstResultOptional()).thenReturn(Optional.of(profile));
        PanacheQuery<User> userQuery = mock(PanacheQuery.class);
        when(resource.userRepository.find(anyString(), any(Object[].class))).thenReturn(userQuery);
        when(userQuery.firstResultOptional()).thenReturn(Optional.of(user));

        Response response = resource.getPublicProfile(userId);

        assertEquals(Response.Status.OK.getStatusCode(), response.getStatus());
        ApiResponse<?> envelope = (ApiResponse<?>) response.getEntity();
        @SuppressWarnings("unchecked")
        Map<String, Object> data = (Map<String, Object>) envelope.getData();
        assertNotNull(data);
        assertEquals("Scout Test", data.get("displayName"));
        assertFalse(data.containsKey("email"));
        assertFalse(data.containsKey("savedFilters"));
        assertFalse(data.containsKey("searchHistory"));
        assertFalse(data.containsKey("privateNotes"));
    }

    private ScoutProfileResource resourceFor(UUID userId) {
        ScoutProfileResource resource = new ScoutProfileResource();
        resource.profileRepository = mock(ScoutProfileRepository.class);
        resource.userRepository = mock(UserRepository.class);
        resource.securityService = mock(RoleBasedSecurityService.class);
        when(resource.securityService.getCurrentUserId()).thenReturn(userId);
        when(resource.securityService.hasRole(UserRole.SCOUT)).thenReturn(true);
        when(resource.securityService.hasAssignedRole(UserRole.SCOUT)).thenReturn(true);
        return resource;
    }
}
