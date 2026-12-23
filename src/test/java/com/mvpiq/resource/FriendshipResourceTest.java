package com.mvpiq.resource;

import com.mvpiq.security.RoleBasedSecurityService;
import com.mvpiq.service.FriendshipService;
import jakarta.ws.rs.ForbiddenException;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

class FriendshipResourceTest {

    @Test
    void rejectsRequestsMadeOnBehalfOfAnotherUser() {
        UUID requestedUserId = UUID.randomUUID();
        RoleBasedSecurityService security = mock(RoleBasedSecurityService.class);
        FriendshipService service = mock(FriendshipService.class);
        FriendshipResource resource = new FriendshipResource();
        resource.securityService = security;
        resource.service = service;

        when(security.isOwner(requestedUserId)).thenReturn(false);

        assertThrows(ForbiddenException.class, () -> resource.friends(requestedUserId));
        verifyNoInteractions(service);
    }

    @Test
    void allowsTheAuthenticatedUserToReadTheirFriends() {
        UUID userId = UUID.randomUUID();
        RoleBasedSecurityService security = mock(RoleBasedSecurityService.class);
        FriendshipService service = mock(FriendshipService.class);
        FriendshipResource resource = new FriendshipResource();
        resource.securityService = security;
        resource.service = service;

        when(security.isOwner(userId)).thenReturn(true);
        when(service.getFriends(userId)).thenReturn(java.util.List.of());

        resource.friends(userId);

        verify(service).getFriends(userId);
    }
}
