package com.mvpiq.resource;

import com.mvpiq.security.RoleBasedSecurityService;
import com.mvpiq.service.EventService;
import jakarta.ws.rs.ForbiddenException;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

class EventResourceTest {

    @Test
    void rejectsEventCreationOnBehalfOfAnotherUser() {
        UUID currentUser = UUID.randomUUID();
        UUID spoofedCreator = UUID.randomUUID();
        RoleBasedSecurityService security = mock(RoleBasedSecurityService.class);
        EventService service = mock(EventService.class);
        EventResource resource = new EventResource();
        resource.securityService = security;
        resource.service = service;

        when(security.getCurrentUserId()).thenReturn(currentUser);

        assertThrows(ForbiddenException.class, () -> resource.create(spoofedCreator, null));
        verifyNoInteractions(service);
    }

    @Test
    void participantListIsNotVisibleToNonParticipants() {
        UUID currentUser = UUID.randomUUID();
        UUID eventId = UUID.randomUUID();
        RoleBasedSecurityService security = mock(RoleBasedSecurityService.class);
        EventService service = mock(EventService.class);
        EventResource resource = new EventResource();
        resource.securityService = security;
        resource.service = service;

        when(security.getCurrentUserId()).thenReturn(currentUser);
        doThrow(new jakarta.ws.rs.NotFoundException()).when(service)
                .requireParticipantsAccess(eventId, currentUser);

        assertThrows(jakarta.ws.rs.NotFoundException.class,
                () -> resource.getParticipants(eventId, null));
        verify(service, never()).getParticipants(eventId, null);
    }
}
