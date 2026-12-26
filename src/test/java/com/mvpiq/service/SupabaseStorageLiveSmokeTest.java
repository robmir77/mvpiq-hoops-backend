package com.mvpiq.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.io.File;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Base64;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Opt-in DATA-020 live smoke test. It uses only a disposable synthetic byte
 * sequence and a dedicated prefix; never point it at Production.
 *
 * Enable at the final test campaign with -Ddata020.live=true and provide
 * SUPABASE_URL plus SUPABASE_SECRET_KEY in the process environment.
 */
class SupabaseStorageLiveSmokeTest {

    @Test
    @EnabledIfSystemProperty(named = "data020.live", matches = "true")
    void validationPrivateBucketUploadAccessExpiryAndDelete() throws Exception {
        String url = System.getenv("SUPABASE_URL");
        String key = System.getenv("SUPABASE_SECRET_KEY");
        assertNotNull(url, "SUPABASE_URL must be supplied for the live smoke test");
        assertNotNull(key, "SUPABASE_SECRET_KEY must be supplied for the live smoke test");

        SupabaseStorageService storage = new SupabaseStorageService();
        storage.supabaseUrl = url.replaceAll("/+$", "");
        storage.secretKey = Optional.of(key);

        String bucket = "private-videos";
        String path = "data020-smoke/" + UUID.randomUUID() + ".mp4";
        Path synthetic = Files.createTempFile("mvpiq-data020-", ".mp4");
        boolean uploaded = false;
        try {
            // Small synthetic MP4 header fragment; no athlete footage or personal data.
            Files.write(synthetic, new byte[]{0, 0, 0, 24, 102, 116, 121, 112, 105, 115, 111, 109});
            storage.verifyPrivateVideoBucket("videos");
            storage.verifyPrivateVideoBucket(bucket);
            String privateObjectUrl = storage.uploadVideo(synthetic.toFile(), path, "video/mp4", bucket, false);
            uploaded = true;
            assertTrue(privateObjectUrl.contains("/storage/v1/object/" + bucket + "/"),
                    "Private upload must return the private object route");
            assertFalse(privateObjectUrl.contains("/storage/v1/object/public/"),
                    "Private upload must never return a public object URL");
            assertTrue(storage.listBucketObjects(bucket).contains(path),
                    "Storage inventory must return the uploaded synthetic object");

            storage.verifyAnonymousObjectAccessDenied(path, bucket);
            String signedUrl = storage.createSignedVideoUrl(path, 60, bucket);
            long expiry = extractExpiry(signedUrl);
            long now = Instant.now().getEpochSecond();
            assertTrue(expiry > now, "Signed URL must not already be expired");
            assertTrue(expiry <= now + 60, "Signed URL must expire within the 60-second policy");

            storage.deleteVideo(path, bucket);
            storage.verifyObjectNotFound(path, bucket);
            assertFalse(storage.listBucketObjects(bucket).contains(path),
                    "Storage inventory must no longer return the deleted object");
            uploaded = false;
        } finally {
            if (uploaded) {
                try {
                    storage.deleteVideo(path, bucket);
                    storage.verifyObjectNotFound(path, bucket);
                } catch (RuntimeException cleanupFailure) {
                    // Preserve the original test failure; CI output contains no key, URL or object bytes.
                    System.err.println("DATA-020 cleanup could not be confirmed; operator reconciliation is required.");
                }
            }
            Files.deleteIfExists(synthetic);
        }
    }

    @Test
    @EnabledIfSystemProperty(named = "data020.live", matches = "true")
    void validationPrivateMatchReportsBucketUploadAccessExpiryAndDelete() throws Exception {
        String url = System.getenv("SUPABASE_URL");
        String key = System.getenv("SUPABASE_SECRET_KEY");
        assertNotNull(url, "SUPABASE_URL must be supplied for the live smoke test");
        assertNotNull(key, "SUPABASE_SECRET_KEY must be supplied for the live smoke test");

        SupabaseStorageService storage = new SupabaseStorageService();
        storage.supabaseUrl = url.replaceAll("/+$", "");
        storage.secretKey = Optional.of(key);
        storage.matchReportsBucket = "match-reports";

        String bucket = "match-reports";
        String path = "data020-smoke/" + UUID.randomUUID() + ".pdf";
        Path synthetic = Files.createTempFile("mvpiq-data020-report-", ".pdf");
        boolean uploaded = false;
        try {
            // Minimal synthetic PDF header; contains no match, team or player data.
            Files.write(synthetic, "%PDF-1.4\n% synthetic DATA-020 smoke\n%%EOF".getBytes(java.nio.charset.StandardCharsets.US_ASCII));
            String storedPath = storage.uploadMatchReport(synthetic.toFile(), path, "application/pdf");
            assertEquals(path, storedPath);
            uploaded = true;

            storage.verifyAnonymousObjectAccessDenied(path, bucket);
            String signedUrl = storage.createSignedMatchReportUrl(path, 60);
            long expiry = extractExpiry(signedUrl);
            long now = Instant.now().getEpochSecond();
            assertTrue(expiry > now, "Signed report URL must not already be expired");
            assertTrue(expiry <= now + 60, "Signed report URL must expire within the 60-second policy");

            storage.deleteMatchReport(path);
            storage.verifyObjectNotFound(path, bucket);
            assertFalse(storage.listBucketObjects(bucket).contains(path),
                    "Storage inventory must no longer return the deleted report");
            uploaded = false;
        } finally {
            if (uploaded) {
                try {
                    storage.deleteMatchReport(path);
                    storage.verifyObjectNotFound(path, bucket);
                } catch (RuntimeException cleanupFailure) {
                    System.err.println("DATA-020 report cleanup could not be confirmed; operator reconciliation is required.");
                }
            }
            Files.deleteIfExists(synthetic);
        }
    }

    private long extractExpiry(String signedUrl) throws Exception {
        String query = URI.create(signedUrl).getRawQuery();
        assertNotNull(query, "Signed URL must contain a token");
        String token = java.util.Arrays.stream(query.split("&"))
                .filter(part -> part.startsWith("token="))
                .map(part -> java.net.URLDecoder.decode(part.substring("token=".length()), java.nio.charset.StandardCharsets.UTF_8))
                .findFirst().orElseThrow();
        String[] segments = token.split("\\.");
        assertEquals(3, segments.length, "Storage signed token must be a JWT");
        byte[] payload = Base64.getUrlDecoder().decode(segments[1]);
        JsonNode claims = new ObjectMapper().readTree(payload);
        return claims.path("exp").asLong(0L);
    }
}
