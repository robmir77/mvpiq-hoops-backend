package com.mvpiq.resource;

import com.mvpiq.enums.UserRole;
import com.mvpiq.model.User;
import com.mvpiq.model.TrainerProfile;
import com.mvpiq.repositories.TrainerProfileRepository;
import com.mvpiq.repositories.UserRepository;
import com.mvpiq.security.RoleBasedSecurityService;
import io.quarkus.hibernate.orm.panache.PanacheQuery;
import jakarta.ws.rs.ForbiddenException;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Response;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class TrainerProfileResourceTest {

    @Test
    void trainerWithoutProfileReceivesPrivateEmptyProfile() {
        UUID userId = UUID.randomUUID();
        TrainerProfileResource resource = resourceFor(userId);
        when(resource.profileRepository.findByUserId(userId)).thenReturn(Optional.empty());

        Response response = resource.getMyProfile();

        assertEquals(Response.Status.OK.getStatusCode(), response.getStatus());
        verify(resource.profileRepository).findByUserId(userId);
    }

    @Test
    void trainerCanCreateOwnProfileAndDefaultsToPrivateVisibility() {
        UUID userId = UUID.randomUUID();
        TrainerProfileResource resource = resourceFor(userId);
        User user = new User();
        user.setId(userId);
        user.setStatus("ACTIVE");
        when(resource.userRepository.findById(userId)).thenReturn(user);
        when(resource.profileRepository.findByUserId(userId)).thenReturn(Optional.empty());

        TrainerProfileResource.ProfileInput input = new TrainerProfileResource.ProfileInput();
        input.setHeadline("  Coach giovanile  ");
        input.setSpecializations(List.of("SHOOTING", "DEFENSE"));

        Response response = resource.saveMyProfile(input);

        assertEquals(Response.Status.OK.getStatusCode(), response.getStatus());
        org.mockito.ArgumentCaptor<TrainerProfile> profileCaptor =
                org.mockito.ArgumentCaptor.forClass(TrainerProfile.class);
        verify(resource.profileRepository).persist(profileCaptor.capture());
        TrainerProfile saved = profileCaptor.getValue();
        assertSame(user, saved.getUser());
        assertEquals("Coach giovanile", saved.getHeadline());
        assertEquals("PRIVATE", saved.getVisibility());
        assertEquals(List.of("SHOOTING", "DEFENSE"), saved.getSpecializations());
    }

    @Test
    void trainerRoleWithoutActiveAssignmentIsRejectedBeforeRepositoryAccess() {
        UUID userId = UUID.randomUUID();
        TrainerProfileResource resource = resourceFor(userId);
        when(resource.securityService.hasAssignedRole(UserRole.TRAINER)).thenReturn(false);

        assertThrows(ForbiddenException.class, resource::getMyProfile);
        verifyNoInteractions(resource.profileRepository, resource.userRepository);
    }

    @Test
    void invalidSpecializationIsRejectedBeforeUserLookup() {
        UUID userId = UUID.randomUUID();
        TrainerProfileResource resource = resourceFor(userId);
        TrainerProfileResource.ProfileInput input = new TrainerProfileResource.ProfileInput();
        input.setSpecializations(List.of("UNVERIFIED_CERTIFICATION"));

        assertThrows(WebApplicationException.class, () -> resource.saveMyProfile(input));
        verifyNoInteractions(resource.userRepository, resource.profileRepository);
    }

    @Test
    @SuppressWarnings("unchecked")
    void privateTrainerProfileIsNotReturnedByPublicEndpoint() {
        UUID userId = UUID.randomUUID();
        TrainerProfileResource resource = resourceFor(userId);
        PanacheQuery<com.mvpiq.model.TrainerProfile> query = mock(PanacheQuery.class);
        when(resource.profileRepository.find(anyString(), any(Object[].class))).thenReturn(query);
        when(query.firstResultOptional()).thenReturn(Optional.empty());

        Response response = resource.getPublicProfile(userId);

        assertEquals(Response.Status.NOT_FOUND.getStatusCode(), response.getStatus());
    }

    private TrainerProfileResource resourceFor(UUID userId) {
        TrainerProfileResource resource = new TrainerProfileResource();
        resource.profileRepository = mock(TrainerProfileRepository.class);
        resource.userRepository = mock(UserRepository.class);
        resource.securityService = mock(RoleBasedSecurityService.class);
        when(resource.securityService.getCurrentUserId()).thenReturn(userId);
        when(resource.securityService.hasRole(UserRole.TRAINER)).thenReturn(true);
        when(resource.securityService.hasAssignedRole(UserRole.TRAINER)).thenReturn(true);
        return resource;
    }
}
