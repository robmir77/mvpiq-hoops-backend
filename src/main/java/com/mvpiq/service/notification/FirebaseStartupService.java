package com.mvpiq.service.notification;

import io.quarkus.logging.Log;
import io.quarkus.runtime.Startup;
import jakarta.annotation.PostConstruct;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.eclipse.microprofile.config.inject.ConfigProperty;

import java.nio.file.Files;
import java.nio.file.Path;

@Startup
@ApplicationScoped
public class FirebaseStartupService {

    @Inject
    FirebaseService firebaseService;

    @ConfigProperty(name = "firebase.service-account-json", defaultValue = "__DISABLED__")
    String serviceAccountJson;

    @ConfigProperty(name = "firebase.config.path", defaultValue = "firebase-service-account.json")
    String configPath;

    @PostConstruct
    void initialize() {
        try {
            String credentials = serviceAccountJson;
            if (credentials == null || credentials.isBlank() || "__DISABLED__".equals(credentials)) {
                Path path = Path.of(configPath);
                if (Files.isRegularFile(path)) {
                    credentials = Files.readString(path);
                }
            }

            if (credentials == null || credentials.isBlank() || "__DISABLED__".equals(credentials)) {
                Log.warn("Firebase push notifications are disabled: configure FIREBASE_SERVICE_ACCOUNT_JSON or FIREBASE_CONFIG_PATH");
                return;
            }

            firebaseService.initializeFirebase(credentials);
            Log.info("Firebase push notifications initialized");
        } catch (Exception e) {
            Log.error("Firebase push notifications could not be initialized; scheduled reminders will remain disabled", e);
        }
    }
}
