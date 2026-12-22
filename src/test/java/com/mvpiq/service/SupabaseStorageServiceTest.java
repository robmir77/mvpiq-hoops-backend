package com.mvpiq.service;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class SupabaseStorageServiceTest {

    @Test
    void legacyServiceRoleIsSentAsApiKeyAndBearerToken() throws Exception {
        assertUploadHeaders(
                "eyJlegacy-service-role-test",
                "Bearer eyJlegacy-service-role-test");
    }

    @Test
    void newSecretKeyIsSentOnlyAsApiKey() throws Exception {
        assertUploadHeaders("sb_secret_test_value", null);
    }

    private void assertUploadHeaders(String key, String expectedAuthorization) throws Exception {
        AtomicReference<String> apiKey = new AtomicReference<>();
        AtomicReference<String> authorization = new AtomicReference<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/storage/v1/object/videos/test.mp4", exchange -> {
            apiKey.set(exchange.getRequestHeaders().getFirst("apikey"));
            authorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
            exchange.sendResponseHeaders(200, -1);
            exchange.close();
        });
        server.start();

        Path file = Files.createTempFile("mvpiq-storage-test-", ".mp4");
        Files.writeString(file, "test-content");
        try {
            SupabaseStorageService service = new SupabaseStorageService();
            service.supabaseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
            service.secretKey = key;
            service.bucket = "videos";

            service.uploadVideo(file.toFile(), "test.mp4");

            assertEquals(key, apiKey.get());
            if (expectedAuthorization == null) {
                assertNull(authorization.get());
            } else {
                assertEquals(expectedAuthorization, authorization.get());
            }
        } finally {
            server.stop(0);
            Files.deleteIfExists(file);
        }
    }
}
