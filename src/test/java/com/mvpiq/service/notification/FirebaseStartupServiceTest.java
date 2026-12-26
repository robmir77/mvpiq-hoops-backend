package com.mvpiq.service.notification;

import org.junit.jupiter.api.Test;

import static org.mockito.Mockito.*;

class FirebaseStartupServiceTest {

    @Test
    void initializesFirebaseFromConfiguredServiceAccountJson() {
        FirebaseService firebaseService = mock(FirebaseService.class);
        FirebaseStartupService startup = new FirebaseStartupService();
        startup.firebaseService = firebaseService;
        startup.serviceAccountJson = "{\"type\":\"service_account\"}";
        startup.configPath = "missing-test-service-account.json";

        startup.initialize();

        verify(firebaseService).initializeFirebase("{\"type\":\"service_account\"}");
    }

    @Test
    void leavesPushDisabledWhenNoServiceAccountIsConfigured() {
        FirebaseService firebaseService = mock(FirebaseService.class);
        FirebaseStartupService startup = new FirebaseStartupService();
        startup.firebaseService = firebaseService;
        startup.serviceAccountJson = "";
        startup.configPath = "missing-test-service-account.json";

        startup.initialize();

        verifyNoInteractions(firebaseService);
    }
}
