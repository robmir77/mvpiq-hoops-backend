package com.mvpiq.resource.notification;

import com.mvpiq.security.RoleBasedSecurityService;
import com.mvpiq.service.notification.NotificationService;
import jakarta.ws.rs.ForbiddenException;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

class NotificationResourceTest {
    @Test
    void rejectsNotificationListForAnotherUser() {
        UUID currentUser = UUID.randomUUID();
        UUID otherUser = UUID.randomUUID();
        RoleBasedSecurityService security = mock(RoleBasedSecurityService.class);
        NotificationService service = mock(NotificationService.class);
        NotificationResource resource = new NotificationResource();
        resource.securityService = security;
        resource.notificationService = service;
        when(security.getCurrentUserId()).thenReturn(currentUser);

        assertThrows(ForbiddenException.class, () -> resource.getUserNotifications(otherUser, null, null));
        verifyNoInteractions(service);
    }

    @Test
    void marksNotificationReadUsingAuthenticatedIdentity() {
        UUID currentUser = UUID.randomUUID();
        UUID notificationId = UUID.randomUUID();
        RoleBasedSecurityService security = mock(RoleBasedSecurityService.class);
        NotificationService service = mock(NotificationService.class);
        NotificationResource resource = new NotificationResource();
        resource.securityService = security;
        resource.notificationService = service;
        when(security.getCurrentUserId()).thenReturn(currentUser);

        resource.markAsRead(notificationId);
        verify(service).markNotificationAsRead(notificationId, currentUser);
    }
}
