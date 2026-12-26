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
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class SupabaseStorageServiceIntegrationTest {
    private HttpServer server;
    private SupabaseStorageService service;
    private final List<String> methods = new ArrayList<>();
    private final List<String> paths = new ArrayList<>();
    private final AtomicInteger signedExpiry = new AtomicInteger();
    private final AtomicInteger deleteStatus = new AtomicInteger(204);
    private final AtomicInteger objectGetStatus = new AtomicInteger(404);
    private final AtomicReference<String> deleteResponseBody = new AtomicReference<>("");
    private final AtomicReference<String> deleteRequestBody = new AtomicReference<>("");
    private final AtomicBoolean bucketPublic = new AtomicBoolean(false);
    private final AtomicBoolean matchReportsBucketExists = new AtomicBoolean(false);
    private final AtomicBoolean matchReportsBucketPublic = new AtomicBoolean(false);

    @BeforeEach
    void startStorageApiContractServer() throws IOException {
        bucketPublic.set(false);
        matchReportsBucketExists.set(false);
        matchReportsBucketPublic.set(false);
        deleteStatus.set(204);
        objectGetStatus.set(404);
        deleteResponseBody.set("");
        deleteRequestBody.set("");
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", this::dispatchStorageRequest);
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
            assertTrue(paths.get(3).endsWith("/object/private-videos"));
            assertTrue(deleteRequestBody.get().contains("\"prefixes\":[\"" + path + "\"]"));
        } finally {
            Files.deleteIfExists(video);
        }
    }

    @Test
    void lazilyCreatesAndValidatesPrivateMatchReportsBucketBeforeUpload() throws Exception {
        service.matchReportsBucket = "match-reports";
        Path report = Files.createTempFile("mvpiq-report-contract-", ".pdf");
        try {
            Files.write(report, "%PDF-1.4\n% synthetic report\n%%EOF".getBytes(java.nio.charset.StandardCharsets.US_ASCII));
            String path = "data020-smoke/test-report.pdf";

            assertEquals(path, service.uploadMatchReport(report.toFile(), path, "application/pdf"));
            String signed = service.createSignedMatchReportUrl(path, 60);
            assertTrue(signed.contains("/object/sign/match-reports/" + path));
            service.deleteMatchReport(path);

            assertTrue(matchReportsBucketExists.get());
            assertEquals(List.of("GET", "POST", "GET", "PUT", "POST", "DELETE"), methods);
            assertTrue(paths.get(0).endsWith("/bucket/match-reports"));
            assertEquals("/storage/v1/bucket", paths.get(1));
            assertTrue(paths.get(2).endsWith("/bucket/match-reports"));
            assertTrue(paths.get(3).contains("/object/match-reports/" + path));
            assertTrue(paths.get(4).contains("/object/sign/match-reports/" + path));
            assertTrue(paths.get(5).endsWith("/object/match-reports"));
            assertTrue(deleteRequestBody.get().contains("\"prefixes\":[\"" + path + "\"]"));
        } finally {
            Files.deleteIfExists(report);
        }
    }

    @Test
    void confirmsMatchReportObjectIsNotAccessibleWithoutAuthentication() {
        service.matchReportsBucket = "match-reports";

        assertDoesNotThrow(() ->
                service.verifyAnonymousObjectAccessDenied("data020-smoke/private-report.pdf", "match-reports"));

        assertEquals(List.of("GET"), methods);
        assertEquals("/storage/v1/object/match-reports/data020-smoke/private-report.pdf", paths.get(0));
    }

    @Test
    void rejectsMatchReportObjectWhenAnonymousRequestSucceeds() {
        objectGetStatus.set(200);

        IllegalStateException failure = assertThrows(IllegalStateException.class,
                () -> service.verifyAnonymousObjectAccessDenied("data020-smoke/public-report.pdf", "match-reports"));

        assertTrue(failure.getMessage().contains("unexpectedly accessible"));
    }

    @Test
    void refusesToUploadWhenExistingMatchReportsBucketIsPublic() throws Exception {
        service.matchReportsBucket = "match-reports";
        matchReportsBucketExists.set(true);
        matchReportsBucketPublic.set(true);
        Path report = Files.createTempFile("mvpiq-report-public-bucket-", ".pdf");
        try {
            Files.write(report, "%PDF-1.4".getBytes(java.nio.charset.StandardCharsets.US_ASCII));

            RuntimeException failure = assertThrows(RuntimeException.class,
                    () -> service.uploadMatchReport(report.toFile(), "data020-smoke/blocked.pdf", "application/pdf"));

            assertTrue(failure.getCause().getMessage().contains("must be private"));
            assertEquals(List.of("GET"), methods);
        } finally {
            Files.deleteIfExists(report);
        }
    }

    @Test
    void treatsHttp400MissingObjectAsIdempotentDelete() {
        deleteStatus.set(400);
        deleteResponseBody.set("{\"statusCode\":\"404\",\"error\":\"not_found\",\"message\":\"Object not found\"}");

        assertDoesNotThrow(() -> service.deleteVideo("data020-smoke/missing.mp4", "private-videos"));
        assertEquals("DELETE", methods.get(0));
        assertEquals("/storage/v1/object/private-videos", paths.get(0));
    }

    @Test
    void doesNotTreatMissingBucketAsMissingObject() {
        deleteStatus.set(400);
        deleteResponseBody.set("{\"message\":\"Bucket not found\"}");

        RuntimeException failure = assertThrows(RuntimeException.class,
                () -> service.deleteVideo("data020-smoke/missing.mp4", "private-videos"));
        assertTrue(failure.getCause().getMessage().contains("HTTP 400"));
    }

    @Test
    void confirmsAmbiguousHttp400ByCheckingBucketAndObjectAbsence() {
        deleteStatus.set(400);
        deleteResponseBody.set("{\"message\":\"Bad request\"}");
        objectGetStatus.set(404);

        assertDoesNotThrow(() -> service.deleteVideo("data020-smoke/missing.mp4", "private-videos"));
        assertEquals(List.of("DELETE", "GET", "GET"), methods);
        assertTrue(paths.get(0).endsWith("/object/private-videos"));
        assertTrue(paths.get(1).endsWith("/bucket/private-videos"));
        assertTrue(paths.get(2).contains("/object/private-videos/data020-smoke/missing.mp4"));
    }

    @Test
    void doesNotTreatAmbiguousHttp400AsSuccessWhenObjectStillExists() {
        deleteStatus.set(400);
        deleteResponseBody.set("{\"message\":\"Bad request\"}");
        objectGetStatus.set(200);

        RuntimeException failure = assertThrows(RuntimeException.class,
                () -> service.deleteVideo("data020-smoke/present.mp4", "private-videos"));
        assertTrue(failure.getCause().getMessage().contains("cleanup was not confirmed"));
    }

    @Test
    void refusesToOperateWhenStorageBucketIsPublic() {
        bucketPublic.set(true);
        assertThrows(IllegalStateException.class, () -> service.verifyPrivateVideoBucket("private-videos"));
    }

    private void dispatchStorageRequest(HttpExchange exchange) throws IOException {
        String path = exchange.getRequestURI().getPath();
        if ("/storage/v1/bucket/private-videos".equals(path)) {
            handleBucket(exchange);
        } else if ("/storage/v1/bucket/match-reports".equals(path)) {
            handleMatchReportsBucket(exchange);
        } else if ("/storage/v1/bucket".equals(path) && "POST".equals(exchange.getRequestMethod())) {
            handleCreateBucket(exchange);
        } else if ("/storage/v1/object/private-videos".equals(path)
                || "/storage/v1/object/match-reports".equals(path)) {
            handleDeleteBucketObjects(exchange);
        } else if (path.startsWith("/storage/v1/object/sign/")) {
            handleSignedUrl(exchange);
        } else if (path.startsWith("/storage/v1/object/private-videos/")
                || path.startsWith("/storage/v1/object/match-reports/")) {
            handleObject(exchange);
        } else {
            exchange.sendResponseHeaders(404, -1);
            exchange.close();
        }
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

    private void handleMatchReportsBucket(HttpExchange exchange) throws IOException {
        methods.add(exchange.getRequestMethod());
        paths.add(exchange.getRequestURI().getPath());
        assertEquals("GET", exchange.getRequestMethod());
        assertEquals("sb_secret_integration_test", exchange.getRequestHeaders().getFirst("apikey"));
        if (!matchReportsBucketExists.get()) {
            exchange.sendResponseHeaders(404, -1);
            exchange.close();
            return;
        }
        byte[] response = ("{\"id\":\"match-reports\",\"name\":\"match-reports\",\"public\":"
                + matchReportsBucketPublic.get() + ",\"file_size_limit\":10485760,\"allowed_mime_types\":["
                + "\"application/pdf\",\"image/jpeg\",\"image/png\"]}").getBytes();
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(200, response.length);
        exchange.getResponseBody().write(response);
        exchange.close();
    }

    private void handleCreateBucket(HttpExchange exchange) throws IOException {
        methods.add(exchange.getRequestMethod());
        paths.add(exchange.getRequestURI().getPath());
        assertEquals("POST", exchange.getRequestMethod());
        assertEquals("sb_secret_integration_test", exchange.getRequestHeaders().getFirst("apikey"));
        String body = new String(exchange.getRequestBody().readAllBytes());
        assertTrue(body.contains("\"id\":\"match-reports\""));
        assertTrue(body.contains("\"public\":false"));
        assertTrue(body.contains("\"file_size_limit\":10485760"));
        assertTrue(body.contains("\"application/pdf\""));
        assertTrue(body.contains("\"image/jpeg\""));
        assertTrue(body.contains("\"image/png\""));
        matchReportsBucketExists.set(true);
        exchange.sendResponseHeaders(201, -1);
        exchange.close();
    }

    private void handleDeleteBucketObjects(HttpExchange exchange) throws IOException {
        methods.add(exchange.getRequestMethod());
        paths.add(exchange.getRequestURI().getPath());
        assertEquals("DELETE", exchange.getRequestMethod());
        assertEquals("sb_secret_integration_test", exchange.getRequestHeaders().getFirst("apikey"));
        assertEquals("application/json", exchange.getRequestHeaders().getFirst("Content-Type"));
        deleteRequestBody.set(new String(exchange.getRequestBody().readAllBytes()));
        if (deleteStatus.get() == 204) {
            exchange.sendResponseHeaders(204, -1);
        } else {
            byte[] response = deleteResponseBody.get().getBytes();
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(deleteStatus.get(), response.length);
            exchange.getResponseBody().write(response);
        }
        exchange.close();
    }

    private void handleObject(HttpExchange exchange) throws IOException {
        methods.add(exchange.getRequestMethod());
        paths.add(exchange.getRequestURI().getPath());
        if (exchange.getRequestHeaders().getFirst("apikey") == null) {
            assertNull(exchange.getRequestHeaders().getFirst("Authorization"));
            exchange.sendResponseHeaders(objectGetStatus.get(), -1);
            exchange.close();
            return;
        }
        assertEquals("sb_secret_integration_test", exchange.getRequestHeaders().getFirst("apikey"));
        assertNull(exchange.getRequestHeaders().getFirst("Authorization"));
        if ("PUT".equals(exchange.getRequestMethod())) {
            String contentType = exchange.getRequestHeaders().getFirst("Content-Type");
            if (exchange.getRequestURI().getPath().contains("/object/match-reports/")) {
                assertEquals("application/pdf", contentType);
            } else {
                assertTrue(contentType.startsWith("video/"));
            }
            exchange.getRequestBody().transferTo(java.io.OutputStream.nullOutputStream());
        }
        if ("DELETE".equals(exchange.getRequestMethod())) {
            int status = deleteStatus.get();
            String body = deleteResponseBody.get();
            if (status == 204) {
                exchange.sendResponseHeaders(status, -1);
            } else {
                byte[] response = body.getBytes();
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                exchange.sendResponseHeaders(status, response.length);
                exchange.getResponseBody().write(response);
            }
        } else if ("GET".equals(exchange.getRequestMethod())) {
            exchange.sendResponseHeaders(objectGetStatus.get(), -1);
        } else {
            exchange.sendResponseHeaders(200, -1);
        }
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
        String requestPath = exchange.getRequestURI().getPath();
        String bucketName = requestPath.contains("/match-reports/") ? "match-reports" : "private-videos";
        String objectPath = requestPath.substring(requestPath.indexOf(bucketName + "/") + bucketName.length() + 1);
        byte[] response = ("{\"signedURL\":\"/object/sign/" + bucketName + "/" + objectPath + "?token=contract\"}")
                .getBytes();
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(200, response.length);
        exchange.getResponseBody().write(response);
        exchange.close();
    }
}
