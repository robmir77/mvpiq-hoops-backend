package com.mvpiq.resource;

import com.mvpiq.security.RoleBasedSecurityService;
import com.mvpiq.service.MediaService;
import jakarta.ws.rs.ForbiddenException;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class MediaResourceTest {

    @Test
    void privateVideoReadUsesAuthenticatedIdentityInsteadOfRequesterId() {
        UUID currentUser = UUID.randomUUID();
        UUID athleteId = UUID.randomUUID();
        RoleBasedSecurityService security = mock(RoleBasedSecurityService.class);
        MediaService service = mock(MediaService.class);
        MediaResource resource = new MediaResource();
        resource.securityService = security;
        resource.mediaService = service;

        when(security.getCurrentUserId()).thenReturn(currentUser);
        when(service.getVideosByAthlete(athleteId, currentUser)).thenReturn(List.of());

        var response = resource.getVideos(athleteId, currentUser);

        assertEquals(200, response.getStatus());
        verify(service).getVideosByAthlete(athleteId, currentUser);
    }

    @Test
    void rejectsSpoofedRequesterId() {
        UUID currentUser = UUID.randomUUID();
        UUID otherUser = UUID.randomUUID();
        RoleBasedSecurityService security = mock(RoleBasedSecurityService.class);
        MediaService service = mock(MediaService.class);
        MediaResource resource = new MediaResource();
        resource.securityService = security;
        resource.mediaService = service;

        when(security.getCurrentUserId()).thenReturn(currentUser);

        assertThrows(ForbiddenException.class, () -> resource.getVideos(UUID.randomUUID(), otherUser));
        verifyNoInteractions(service);
    }
}
