package com.mvpiq.resource;

import com.mvpiq.security.RoleBasedSecurityService;
import com.mvpiq.service.ScoutService;
import jakarta.ws.rs.ForbiddenException;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

class ScoutResourceTest {
    @Test
    void scoutCannotListAnotherScoutsSavedFilters() {
        UUID current = UUID.randomUUID();
        UUID other = UUID.randomUUID();
        RoleBasedSecurityService security = mock(RoleBasedSecurityService.class);
        ScoutService service = mock(ScoutService.class);
        ScoutResource resource = new ScoutResource();
        resource.securityService = security;
        resource.scoutService = service;
        when(security.getCurrentUserId()).thenReturn(current);

        assertThrows(ForbiddenException.class, () -> resource.getScoutSavedFilters(other));
        verifyNoInteractions(service);
    }
}
