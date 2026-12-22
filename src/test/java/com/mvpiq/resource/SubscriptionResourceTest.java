package com.mvpiq.resource;

import com.mvpiq.security.RoleBasedSecurityService;
import com.mvpiq.service.SubscriptionService;
import jakarta.ws.rs.ForbiddenException;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

class SubscriptionResourceTest {
    @Test
    void rejectsSubscriptionLookupForAnotherUser() {
        UUID current = UUID.randomUUID();
        UUID other = UUID.randomUUID();
        RoleBasedSecurityService security = mock(RoleBasedSecurityService.class);
        SubscriptionService service = mock(SubscriptionService.class);
        SubscriptionResource resource = new SubscriptionResource();
        resource.securityService = security;
        resource.subscriptionService = service;
        when(security.getCurrentUserId()).thenReturn(current);

        assertThrows(ForbiddenException.class, () -> resource.getSubscriptionDetails(other));
        verifyNoInteractions(service);
    }
}
