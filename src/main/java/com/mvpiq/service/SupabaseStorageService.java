package com.mvpiq.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import io.quarkus.runtime.StartupEvent;
import org.jboss.logging.Logger;
import org.eclipse.microprofile.config.inject.ConfigProperty;

import java.io.File;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Optional;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;

@ApplicationScoped
public class SupabaseStorageService {

    private static final Logger LOG = Logger.getLogger(SupabaseStorageService.class);

    @ConfigProperty(name = "supabase.bucket.videos")
    String bucket;

    @ConfigProperty(name = "supabase.bucket.private-videos", defaultValue = "private-videos")
    String privateVideosBucket;

    @ConfigProperty(name = "supabase.url")
    String supabaseUrl;

    @ConfigProperty(name = "supabase.secret.key")
    Optional<String> secretKey;

    @ConfigProperty(name = "supabase.bucket.profile-images")
    String profileImagesBucket;

    @ConfigProperty(name = "supabase.bucket.match-reports", defaultValue = "match-reports")
    String matchReportsBucket;

    public String uploadVideo(File file, String path) {
        return uploadVideo(file, path, "video/mp4", bucket, true);
    }

    public String uploadVideo(File file, String path, String contentType) {
        return uploadVideo(file, path, contentType, bucket, true);
    }

    public String uploadVideo(File file, String path, String contentType, String targetBucket, boolean isPublic) {
        try {
            HttpClient client = HttpClient.newHttpClient();
            HttpRequest request = authorizedRequest(
                    supabaseUrl + "/storage/v1/object/" + targetBucket + "/" + path)
                    .header("Content-Type", contentType == null ? "video/mp4" : contentType)
                    .PUT(HttpRequest.BodyPublishers.ofFile(file.toPath()))
                    .build();

            HttpResponse<String> response =
                    client.send(request, HttpResponse.BodyHandlers.ofString());

            if (response.statusCode() != 200) {
                throw new RuntimeException("Upload failed: " + response.body());
            }

            return isPublic
                    ? supabaseUrl + "/storage/v1/object/public/" + targetBucket + "/" + path
                    : supabaseUrl + "/storage/v1/object/" + targetBucket + "/" + path;

        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    public String createSignedVideoUrl(String path, int expiresInSeconds) {
        return createSignedVideoUrl(path, expiresInSeconds, bucket);
    }

    public String createSignedVideoUrl(String path, int expiresInSeconds, String targetBucket) {
        try {
            HttpClient client = HttpClient.newHttpClient();
            HttpRequest request = authorizedRequest(
                    supabaseUrl + "/storage/v1/object/sign/" + targetBucket + "/" + path)
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString("{\"expiresIn\":" + expiresInSeconds + "}"))
                    .build();
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                throw new RuntimeException("Signed URL creation failed: " + response.body());
            }
            java.util.regex.Matcher matcher = java.util.regex.Pattern
                    .compile("\"signedURL\"\\s*:\\s*\"([^\"]+)\"")
                    .matcher(response.body());
            if (!matcher.find()) throw new RuntimeException("Supabase response did not contain signedURL");
            String signedPath = matcher.group(1).replace("\\/", "/");
            return signedPath.startsWith("http") ? signedPath : supabaseUrl + "/storage/v1" + signedPath;
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    public void deleteVideo(String path) {
        deleteVideo(path, bucket);
    }

    public void deleteVideo(String path, String targetBucket) {
        try {
            HttpClient client = HttpClient.newHttpClient();
            HttpRequest request = authorizedRequest(
                    supabaseUrl + "/storage/v1/object/" + targetBucket + "/" + path)
                    .DELETE()
                    .build();
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200 && response.statusCode() != 204) {
                throw new RuntimeException("Delete failed: " + response.body());
            }
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    public String uploadProfileImage(File file, String path, String contentType) {
        try {
            HttpClient client = HttpClient.newHttpClient();
            HttpRequest request = authorizedRequest(
                    supabaseUrl + "/storage/v1/object/" + profileImagesBucket + "/" + path)
                    .header("Content-Type", contentType)
                    .PUT(HttpRequest.BodyPublishers.ofFile(file.toPath()))
                    .build();

            HttpResponse<String> response =
                    client.send(request, HttpResponse.BodyHandlers.ofString());

            if (response.statusCode() != 200 && response.statusCode() != 201) {
                throw new RuntimeException("Upload failed: " + response.body());
            }

            return supabaseUrl + "/storage/v1/object/public/" + profileImagesBucket + "/" + path;

        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }


    void hardenVideoBucketsAtStartup(@Observes StartupEvent event) {
        // Do not block Quarkus readiness on an external Storage API call.
        // Uploads independently repeat and require the full verification synchronously.
        CompletableFuture.runAsync(() -> {
            try {
                secureVideoBuckets(privateVideosBucket);
            } catch (RuntimeException exception) {
                LOG.error("Video Storage hardening could not be verified at startup; video uploads remain blocked.", exception);
            }
        });
    }

    /**
     * Enforces the media bucket security baseline before any video upload:
     * private access, 10 MB maximum, and only the video containers inspected by the API.
     * The legacy public bucket is also made private; current inventory has been checked
     * and contains no video objects.
     */
    public void secureVideoBuckets(String privateBucket) {
        secureVideoBucket(privateBucket);
        if (bucket != null && !bucket.equals(privateBucket)) secureVideoBucket(bucket);
    }

    private void secureVideoBucket(String targetBucket) {
        try {
            HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
            String bucketUrl = supabaseUrl + "/storage/v1/bucket/" + targetBucket;
            HttpRequest lookup = authorizedRequest(bucketUrl).timeout(Duration.ofSeconds(10)).GET().build();
            HttpResponse<String> found = client.send(lookup, HttpResponse.BodyHandlers.ofString());
            if (found.statusCode() != 200) {
                throw new IllegalStateException("Unable to inspect video bucket " + targetBucket
                        + ": HTTP " + found.statusCode());
            }
            String body = new ObjectMapper().writeValueAsString(Map.of(
                    "public", false,
                    "file_size_limit", 10L * 1024L * 1024L,
                    "allowed_mime_types", List.of(
                            "video/mp4", "video/quicktime", "video/webm", "video/x-msvideo")));
            HttpRequest update = authorizedRequest(bucketUrl)
                    .header("Content-Type", "application/json")
                    .timeout(Duration.ofSeconds(10))
                    .PUT(HttpRequest.BodyPublishers.ofString(body)).build();
            HttpResponse<String> updated = client.send(update, HttpResponse.BodyHandlers.ofString());
            if (updated.statusCode() != 200) {
                throw new IllegalStateException("Unable to secure video bucket " + targetBucket
                        + ": HTTP " + updated.statusCode());
            }
            HttpResponse<String> verified = client.send(lookup, HttpResponse.BodyHandlers.ofString());
            if (verified.statusCode() != 200) {
                throw new IllegalStateException("Unable to verify secured video bucket " + targetBucket
                        + ": HTTP " + verified.statusCode());
            }
            JsonNode config = new ObjectMapper().readTree(verified.body());
            Set<String> mimeTypes = new java.util.HashSet<>();
            JsonNode allowed = config.path("allowed_mime_types");
            if (allowed.isArray()) allowed.forEach(value -> mimeTypes.add(value.asText()));
            if (config.path("public").asBoolean(true)
                    || config.path("file_size_limit").asLong(-1L) != 10L * 1024L * 1024L
                    || !mimeTypes.equals(Set.of("video/mp4", "video/quicktime", "video/webm", "video/x-msvideo"))) {
                throw new IllegalStateException("Video bucket " + targetBucket
                        + " does not satisfy the private/MIME/size security baseline.");
            }
        } catch (Exception e) {
            throw new IllegalStateException("Unable to enforce private video bucket configuration.", e);
        }
    }

    /** Uploads a private match report document. The bucket is provisioned lazily and is never public. */
    public String uploadMatchReport(File file, String path, String contentType) {
        try {
            ensureMatchReportsBucket();
            HttpRequest request = authorizedRequest(
                    supabaseUrl + "/storage/v1/object/" + matchReportsBucket + "/" + path)
                    .header("Content-Type", contentType)
                    .header("x-upsert", "false")
                    .PUT(HttpRequest.BodyPublishers.ofFile(file.toPath()))
                    .build();
            HttpResponse<String> response = HttpClient.newHttpClient()
                    .send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200 && response.statusCode() != 201) {
                throw new RuntimeException("Private report upload failed: HTTP " + response.statusCode());
            }
            return path;
        } catch (Exception e) {
            throw new RuntimeException("Unable to upload private match report", e);
        }
    }

    /** Returns a short-lived URL; callers must authorize the report before invoking this method. */
    public String createSignedMatchReportUrl(String path, int expiresInSeconds) {
        return createSignedVideoUrl(path, expiresInSeconds, matchReportsBucket);
    }

    public void deleteMatchReport(String path) {
        if (path == null || path.isBlank()) return;
        deleteVideo(path, matchReportsBucket);
    }

    private void ensureMatchReportsBucket() throws Exception {
        HttpClient client = HttpClient.newHttpClient();
        HttpRequest lookup = authorizedRequest(
                supabaseUrl + "/storage/v1/bucket/" + matchReportsBucket).GET().build();
        HttpResponse<String> found = client.send(lookup, HttpResponse.BodyHandlers.ofString());
        if (found.statusCode() == 200) {
            validateMatchReportsBucket(found.body());
            return;
        }
        if (found.statusCode() != 404) {
            throw new IllegalStateException("Unable to inspect private report bucket: HTTP " + found.statusCode());
        }
        String body = "{\"id\":\"" + matchReportsBucket + "\",\"name\":\""
                + matchReportsBucket + "\",\"public\":false,\"file_size_limit\":10485760,"
                + "\"allowed_mime_types\":[\"application/pdf\",\"image/jpeg\",\"image/png\"]}";
        HttpRequest create = authorizedRequest(supabaseUrl + "/storage/v1/bucket")
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body)).build();
        HttpResponse<String> created = client.send(create, HttpResponse.BodyHandlers.ofString());
        if (created.statusCode() != 200 && created.statusCode() != 201 && created.statusCode() != 409) {
            throw new IllegalStateException("Unable to create private report bucket: HTTP " + created.statusCode());
        }
        HttpResponse<String> verified = client.send(lookup, HttpResponse.BodyHandlers.ofString());
        if (verified.statusCode() != 200) {
            throw new IllegalStateException("Unable to verify private report bucket after creation: HTTP " + verified.statusCode());
        }
        validateMatchReportsBucket(verified.body());
    }

    private void validateMatchReportsBucket(String body) throws Exception {
        JsonNode bucketInfo = new ObjectMapper().readTree(body);
        if (!bucketInfo.has("public") || bucketInfo.path("public").asBoolean(true)) {
            throw new IllegalStateException("The match-reports bucket must be private; refusing to upload official reports.");
        }
        if (bucketInfo.path("file_size_limit").asLong(-1L) != 10L * 1024L * 1024L) {
            throw new IllegalStateException("The match-reports bucket must enforce a 10 MB file size limit.");
        }
        JsonNode mimeTypes = bucketInfo.path("allowed_mime_types");
        java.util.Set<String> allowed = new java.util.HashSet<>();
        if (mimeTypes.isArray()) mimeTypes.forEach(value -> allowed.add(value.asText()));
        if (!allowed.equals(java.util.Set.of("application/pdf", "image/jpeg", "image/png"))) {
            throw new IllegalStateException("The match-reports bucket must allow only PDF, JPEG and PNG files.");
        }
    }

    /**
     * Legacy service_role keys are JWTs and must also be sent as Bearer tokens
     * for the service_role authorization to be applied. New sb_secret_* keys
     * are opaque API keys and must only be sent through the apikey header.
     */
    HttpRequest.Builder authorizedRequest(String url) {
        String key = secretKey
                .filter(value -> !value.isBlank())
                .orElseThrow(() -> new IllegalStateException(
                        "Supabase Storage is not configured. Set SUPABASE_SECRET_KEY before using Storage operations."
                ));

        HttpRequest.Builder request = HttpRequest.newBuilder().uri(URI.create(url));
        request.header("apikey", key);
        if (key.startsWith("eyJ")) {
            request.header("Authorization", "Bearer " + key);
        }
        return request;
    }
}
