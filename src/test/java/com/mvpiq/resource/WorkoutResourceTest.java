package com.mvpiq.resource;

import com.mvpiq.security.RoleBasedSecurityService;
import com.mvpiq.service.WorkoutService;
import jakarta.ws.rs.ForbiddenException;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

class WorkoutResourceTest {
    @Test
    void rejectsAnotherUsersWorkoutBeforeCallingService() {
        UUID currentUser = UUID.randomUUID();
        UUID otherUser = UUID.randomUUID();
        RoleBasedSecurityService security = mock(RoleBasedSecurityService.class);
        WorkoutService service = mock(WorkoutService.class);
        WorkoutResource resource = new WorkoutResource();
        resource.securityService = security;
        resource.workoutService = service;
        when(security.getCurrentUserId()).thenReturn(currentUser);

        assertThrows(ForbiddenException.class, () -> resource.getPlayerWorkoutSessions(otherUser));
        verifyNoInteractions(service);
    }

    @Test
    void bindsWorkoutListToPrincipalWhenLegacyUserIdIsMissing() {
        UUID currentUser = UUID.randomUUID();
        RoleBasedSecurityService security = mock(RoleBasedSecurityService.class);
        WorkoutService service = mock(WorkoutService.class);
        WorkoutResource resource = new WorkoutResource();
        resource.securityService = security;
        resource.workoutService = service;
        when(security.getCurrentUserId()).thenReturn(currentUser);
        when(service.getPlayerSessions(currentUser)).thenReturn(java.util.List.of());

        resource.getPlayerWorkoutSessions(null);
        verify(service).getPlayerSessions(currentUser);
    }
}
