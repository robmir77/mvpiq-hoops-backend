package com.mvpiq.service.notification;

import com.mvpiq.repositories.NotificationRepository;
import com.mvpiq.model.Notification;
import com.mvpiq.enums.NotificationType;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.UUID;
import java.util.Map;

import static org.mockito.Mockito.*;

class NotificationServiceScheduledReminderTest {

    @Test
    void sendsPushAndPersistsReminderWhenFirebaseAndDeviceTokenAreAvailable() {
        UUID userId = UUID.randomUUID();
        FirebaseService firebase = mock(FirebaseService.class);
        NotificationRepository notifications = mock(NotificationRepository.class);
        when(firebase.isInitialized()).thenReturn(true);
        when(firebase.hasActiveDeviceTokens(userId)).thenReturn(true);

        NotificationService service = new NotificationService();
        service.firebaseService = firebase;
        service.notificationRepository = notifications;

        service.sendScheduledTrainingReminderNotification(
                userId,
                UUID.randomUUID(),
                UUID.randomUUID(),
                "Tiro piazzato",
                "SHOOTING",
                "2026-12-28T18:30+01:00",
                "ai-session:occurrence-1"
        );

        verify(notifications).persist(any(Notification.class));
        verify(firebase).sendNotification(eq(userId), eq("È ora di allenarti"),
                contains("Tiro piazzato"), anyMap());
    }

    @Test
    void persistsInAppReminderWhenFirebaseHasNoActiveDeviceToken() {
        FirebaseService firebase = mock(FirebaseService.class);
        NotificationRepository notifications = mock(NotificationRepository.class);
        when(firebase.isInitialized()).thenReturn(true);
        when(firebase.hasActiveDeviceTokens(any())).thenReturn(false);

        NotificationService service = new NotificationService();
        service.firebaseService = firebase;
        service.notificationRepository = notifications;

        service.sendScheduledTrainingReminderNotification(
                UUID.randomUUID(),
                UUID.randomUUID(),
                "Programma tiro",
                "SHOOTING",
                "2026-12-28T18:30+01:00",
                "program:2026-12-28T18:30+01:00"
        );

        verify(firebase).hasActiveDeviceTokens(any());
        ArgumentCaptor<Notification> captor = ArgumentCaptor.forClass(Notification.class);
        verify(notifications).persist(captor.capture());
        assertEquals(NotificationType.TRAINING_REMINDER, captor.getValue().getType());
        assertEquals("program:2026-12-28T18:30+01:00", ((Map<?, ?>) captor.getValue().getData()).get("scheduleKey"));
        assertTrue(captor.getValue().getMessage().contains("Programma tiro"));
    }

    @Test
    void persistsInAppReminderWhenFirebaseIsNotInitialized() {
        FirebaseService firebase = mock(FirebaseService.class);
        NotificationRepository notifications = mock(NotificationRepository.class);
        when(firebase.isInitialized()).thenReturn(false);

        NotificationService service = new NotificationService();
        service.firebaseService = firebase;
        service.notificationRepository = notifications;

        service.sendScheduledTrainingReminderNotification(
                UUID.randomUUID(),
                UUID.randomUUID(),
                "Programma tiro",
                "SHOOTING",
                "2026-12-28T18:30+01:00",
                "program:2026-12-28T18:30+01:00"
        );

        verify(firebase, never()).hasActiveDeviceTokens(any());
        ArgumentCaptor<Notification> captor = ArgumentCaptor.forClass(Notification.class);
        verify(notifications).persist(captor.capture());
        assertEquals(NotificationType.TRAINING_REMINDER, captor.getValue().getType());
        assertEquals("program:2026-12-28T18:30+01:00", ((Map<?, ?>) captor.getValue().getData()).get("scheduleKey"));
    }
}
