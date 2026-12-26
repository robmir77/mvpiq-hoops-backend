package com.mvpiq.service;

import org.junit.jupiter.api.Test;

import java.net.http.HttpRequest;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class SupabaseStorageServiceTest {

    @Test
    void legacyServiceRoleIsSentAsApiKeyAndBearerToken() {
        assertRequestHeaders(
                "eyJlegacy-service-role-test",
                "Bearer eyJlegacy-service-role-test");
    }

    @Test
    void newSecretKeyIsSentOnlyAsApiKey() {
        assertRequestHeaders("sb_secret_test_value", null);
    }

    @Test
    void missingSecretKeyPreventsStorageRequests() {
        SupabaseStorageService service = new SupabaseStorageService();
        service.secretKey = Optional.empty();

        IllegalStateException exception = assertThrows(
                IllegalStateException.class,
                () -> service.authorizedRequest("http://localhost/storage-test"));

        assertEquals(
                "Supabase Storage is not configured. Set SUPABASE_SECRET_KEY before using Storage operations.",
                exception.getMessage());
    }


    @Test
    void signedUrlExpiryIsRestrictedToSixtySeconds() {
        SupabaseStorageService service = new SupabaseStorageService();
        service.secretKey = Optional.of("sb_secret_test_value");

        assertThrows(IllegalArgumentException.class,
                () -> service.createSignedVideoUrl("folder/video.mp4", 61, "private-videos"));
        assertThrows(IllegalArgumentException.class,
                () -> service.createSignedVideoUrl("folder/video.mp4", 0, "private-videos"));
    }

    @Test
    void signedUrlRejectsUnnormalizedObjectPaths() {
        SupabaseStorageService service = new SupabaseStorageService();
        service.secretKey = Optional.of("sb_secret_test_value");

        assertThrows(IllegalArgumentException.class,
                () -> service.createSignedVideoUrl("../private/video.mp4", 60, "private-videos"));
        assertThrows(IllegalArgumentException.class,
                () -> service.createSignedVideoUrl("/private/video.mp4", 60, "private-videos"));
    }

    @Test
    void legacyPublicSignedAndAuthenticatedUrlsResolveToExactObjectCoordinates() {
        SupabaseStorageService service = new SupabaseStorageService();
        service.supabaseUrl = "https://project-ref.supabase.co";

        assertEquals(
                Optional.of(new SupabaseStorageService.StorageObjectLocation("videos", "players/42/highlight.mp4")),
                service.parseStorageObjectLocation(
                        "https://project-ref.supabase.co/storage/v1/object/public/videos/players/42/highlight.mp4"));
        assertEquals(
                Optional.of(new SupabaseStorageService.StorageObjectLocation("match-reports", "season 1/report.pdf")),
                service.parseStorageObjectLocation(
                        "https://project-ref.supabase.co/storage/v1/object/sign/match-reports/season%201/report.pdf?token=redacted"));
        assertEquals(
                Optional.of(new SupabaseStorageService.StorageObjectLocation("private-videos", "folder/clip.mov")),
                service.parseStorageObjectLocation(
                        "/storage/v1/object/authenticated/private-videos/folder/clip.mov"));
    }

    @Test
    void legacyStorageUrlResolverRejectsForeignHostsAndUnsafeObjectPaths() {
        SupabaseStorageService service = new SupabaseStorageService();
        service.supabaseUrl = "https://project-ref.supabase.co";

        assertEquals(Optional.empty(), service.parseStorageObjectLocation(
                "https://cdn.example.net/storage/v1/object/public/videos/clip.mp4"));
        assertEquals(Optional.empty(), service.parseStorageObjectLocation(
                "https://other-project.supabase.co/storage/v1/object/public/videos/clip.mp4"));
        assertEquals(Optional.empty(), service.parseStorageObjectLocation(
                "https://project-ref.supabase.co:444/storage/v1/object/public/videos/clip.mp4"));
        assertEquals(Optional.empty(), service.parseStorageObjectLocation(
                "https://project-ref.supabase.co/storage/v1/object/public/videos/folder/../clip.mp4"));
        assertEquals(Optional.empty(), service.parseStorageObjectLocation(
                "https://project-ref.supabase.co/storage/v1/object/public/videos/%2e%2e/clip.mp4"));
        assertEquals(Optional.empty(), service.parseStorageObjectLocation(
                "https://project-ref.supabase.co/storage/v1/object/public/invalid bucket/clip.mp4"));
    }

    private void assertRequestHeaders(String key, String expectedAuthorization) {
        SupabaseStorageService service = new SupabaseStorageService();
        service.secretKey = Optional.of(key);

        HttpRequest request = service.authorizedRequest("http://localhost/storage-test").build();

        assertEquals(key, request.headers().firstValue("apikey").orElse(null));
        assertEquals(expectedAuthorization, request.headers().firstValue("Authorization").orElse(null));
    }
}
