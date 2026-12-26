package com.mvpiq.service;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class SupabaseStorageServiceIntegrationTest {
    private HttpServer server;
    private SupabaseStorageService service;
    private final List<String> methods = new ArrayList<>();
    private final List<String> paths = new ArrayList<>();
    private final AtomicInteger signedExpiry = new AtomicInteger();
    private final java.util.concurrent.atomic.AtomicBoolean bucketPublic = new java.util.concurrent.atomic.AtomicBoolean(false);

    @BeforeEach
    void startStorageApiContractServer() throws IOException {
        bucketPublic.set(false);
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/storage/v1/bucket/private-videos", this::handleBucket);
        server.createContext("/storage/v1/object/private-videos/", this::handleObject);
        server.createContext("/storage/v1/object/sign/private-videos/", this::handleSignedUrl);
        server.start();

        service = new SupabaseStorageService();
        service.supabaseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
        service.secretKey = Optional.of("sb_secret_integration_test");
    }

    @AfterEach
    void stopStorageApiContractServer() {
        if (server != null) server.stop(0);
    }

    @Test
    void privateVideoUploadSigningAndDeletionUseAuthenticatedStorageApiContract() throws Exception {
        Path video = Files.createTempFile("mvpiq-storage-contract-", ".mp4");
        try {
            Files.write(video, new byte[]{0, 0, 0, 24, 102, 116, 121, 112});
            String path = "test-user/test-video.mp4";

            service.verifyPrivateVideoBucket("private-videos");
            String uploadedUrl = service.uploadVideo(video.toFile(), path, "video/mp4", "private-videos", false);
            assertEquals(service.supabaseUrl + "/storage/v1/object/private-videos/" + path, uploadedUrl);
            assertFalse(uploadedUrl.contains("/public/"));

            String signedUrl = service.createSignedVideoUrl(path, 60, "private-videos");
            assertEquals(service.supabaseUrl + "/storage/v1/object/sign/private-videos/" + path + "?token=contract",
                    signedUrl);
            assertEquals(60, signedExpiry.get());

            service.deleteVideo(path, "private-videos");

            assertEquals(List.of("GET", "PUT", "POST", "DELETE"), methods);
            assertEquals(4, paths.size());
            assertTrue(paths.get(0).endsWith("/bucket/private-videos"));
            assertTrue(paths.get(1).contains("/object/private-videos/" + path));
            assertTrue(paths.get(2).contains("/object/sign/private-videos/" + path));
            assertTrue(paths.get(3).contains("/object/private-videos/" + path));
        } finally {
            Files.deleteIfExists(video);
        }
    }

    @Test
    void refusesToOperateWhenStorageBucketIsPublic() {
        bucketPublic.set(true);
        assertThrows(IllegalStateException.class, () -> service.verifyPrivateVideoBucket("private-videos"));
    }

    private void handleBucket(HttpExchange exchange) throws IOException {
        methods.add(exchange.getRequestMethod());
        paths.add(exchange.getRequestURI().getPath());
        assertEquals("GET", exchange.getRequestMethod());
        assertEquals("sb_secret_integration_test", exchange.getRequestHeaders().getFirst("apikey"));
        byte[] response = ("{\"id\":\"private-videos\",\"public\":" + bucketPublic.get() + ",\"file_size_limit\":10485760,"
                + "\"allowed_mime_types\":[\"video/mp4\",\"video/quicktime\",\"video/webm\",\"video/x-msvideo\"]}")
                .getBytes();
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(200, response.length);
        exchange.getResponseBody().write(response);
        exchange.close();
    }

    private void handleObject(HttpExchange exchange) throws IOException {
        methods.add(exchange.getRequestMethod());
        paths.add(exchange.getRequestURI().getPath());
        assertEquals("sb_secret_integration_test", exchange.getRequestHeaders().getFirst("apikey"));
        assertNull(exchange.getRequestHeaders().getFirst("Authorization"));
        if ("PUT".equals(exchange.getRequestMethod())) {
            assertTrue(exchange.getRequestHeaders().getFirst("Content-Type").startsWith("video/"));
            exchange.getRequestBody().transferTo(java.io.OutputStream.nullOutputStream());
        }
        exchange.sendResponseHeaders("DELETE".equals(exchange.getRequestMethod()) ? 204 : 200, -1);
        exchange.close();
    }

    private void handleSignedUrl(HttpExchange exchange) throws IOException {
        methods.add(exchange.getRequestMethod());
        paths.add(exchange.getRequestURI().getPath());
        assertEquals("sb_secret_integration_test", exchange.getRequestHeaders().getFirst("apikey"));
        assertEquals("POST", exchange.getRequestMethod());
        String body = new String(exchange.getRequestBody().readAllBytes());
        assertTrue(body.contains("\"expiresIn\":60"));
        signedExpiry.set(60);
        byte[] response = ("{\"signedURL\":\"/object/sign/private-videos/test-user/test-video.mp4?token=contract\"}")
                .getBytes();
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(200, response.length);
        exchange.getResponseBody().write(response);
        exchange.close();
    }
}
