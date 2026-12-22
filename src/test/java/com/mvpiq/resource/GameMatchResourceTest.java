package com.mvpiq.resource;

import com.mvpiq.enums.UserRole;
import com.mvpiq.security.RoleBasedSecurityService;
import com.mvpiq.service.GameMatchService;
import jakarta.ws.rs.ForbiddenException;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

class GameMatchResourceTest {

    @Test
    void rejectsSpoofedUserIdBeforeAccessingMatches() {
        UUID currentUser = UUID.randomUUID();
        UUID otherUser = UUID.randomUUID();
        RoleBasedSecurityService security = mock(RoleBasedSecurityService.class);
        GameMatchService service = mock(GameMatchService.class);
        GameMatchResource resource = new GameMatchResource();
        resource.securityService = security;
        resource.service = service;

        when(security.getCurrentUserId()).thenReturn(currentUser);
        when(security.hasRole(UserRole.PLAYER)).thenReturn(true);

        assertThrows(ForbiddenException.class, () -> resource.list(otherUser));
        verifyNoInteractions(service);
    }

    @Test
    void usesAuthenticatedIdentityWhenLegacyUserIdIsOmitted() {
        UUID currentUser = UUID.randomUUID();
        RoleBasedSecurityService security = mock(RoleBasedSecurityService.class);
        GameMatchService service = mock(GameMatchService.class);
        GameMatchResource resource = new GameMatchResource();
        resource.securityService = security;
        resource.service = service;

        when(security.getCurrentUserId()).thenReturn(currentUser);
        when(security.hasRole(UserRole.PLAYER)).thenReturn(true);
        when(service.list(currentUser)).thenReturn(java.util.List.of());

        resource.list(null);

        verify(service).list(currentUser);
    }
}
