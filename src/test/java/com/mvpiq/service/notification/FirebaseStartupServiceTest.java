package com.mvpiq.service.notification;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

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
    void fallsBackToRenderDockerSecretFileWhenDefaultPathIsMissing(@TempDir Path tempDir) throws Exception {
        FirebaseService firebaseService = mock(FirebaseService.class);
        FirebaseStartupService startup = new FirebaseStartupService();
        startup.firebaseService = firebaseService;
        startup.serviceAccountJson = "";
        startup.configPath = tempDir.resolve("missing.json").toString();
        Path secretFile = tempDir.resolve("firebase-service-account.json");
        Files.writeString(secretFile, "{\"type\":\"service_account\",\"project_id\":\"validation\"}");
        startup.renderSecretPath = secretFile.toString();

        startup.initialize();

        verify(firebaseService).initializeFirebase("{\"type\":\"service_account\",\"project_id\":\"validation\"}");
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
