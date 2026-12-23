package com.mvpiq.resource;

import com.mvpiq.security.RoleBasedSecurityService;
import com.mvpiq.service.JournalService;
import jakarta.ws.rs.ForbiddenException;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

class JournalResourceTest {
    @Test
    void journalIsPrivateToTheAuthenticatedAthlete() {
        UUID current = UUID.randomUUID();
        UUID other = UUID.randomUUID();
        RoleBasedSecurityService security = mock(RoleBasedSecurityService.class);
        JournalService service = mock(JournalService.class);
        JournalResource resource = new JournalResource();
        resource.securityService = security;
        resource.service = service;
        when(security.getCurrentUserId()).thenReturn(current);

        assertThrows(ForbiddenException.class, () -> resource.list(other, null));
        verifyNoInteractions(service);
    }
}
