package com.mvpiq.service.notification;

import com.mvpiq.repositories.NotificationRepository;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.mockito.Mockito.*;

class NotificationServiceScheduledReminderTest {

    @Test
    void doesNotPersistReminderWhenFirebaseHasNoActiveDeviceToken() {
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
        verifyNoInteractions(notifications);
    }

    @Test
    void doesNotPersistReminderWhenFirebaseIsNotInitialized() {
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
        verifyNoInteractions(notifications);
    }
}
