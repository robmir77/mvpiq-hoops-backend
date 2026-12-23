package com.mvpiq.resource;

import com.mvpiq.security.RoleBasedSecurityService;
import com.mvpiq.service.ShotAnalyticsService;
import jakarta.ws.rs.ForbiddenException;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

class ShotAnalyticsResourceTest {
    @Test
    void rejectsAnalyticsForAnotherUsersSession() {
        UUID current = UUID.randomUUID();
        UUID other = UUID.randomUUID();
        RoleBasedSecurityService security = mock(RoleBasedSecurityService.class);
        ShotAnalyticsService service = mock(ShotAnalyticsService.class);
        ShotAnalyticsResource resource = new ShotAnalyticsResource();
        resource.securityService = security;
        resource.analyticsService = service;
        when(security.getCurrentUserId()).thenReturn(current);
        when(security.hasRole(com.mvpiq.enums.UserRole.ADMIN)).thenReturn(false);

        assertThrows(ForbiddenException.class, () -> resource.getShotChart(UUID.randomUUID(), other));
        verifyNoInteractions(service);
    }
}
