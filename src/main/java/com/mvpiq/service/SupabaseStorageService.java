package com.mvpiq.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.enterprise.context.ApplicationScoped;
import org.eclipse.microprofile.config.inject.ConfigProperty;

import java.io.File;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.Optional;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Optional;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.time.Duration;

@ApplicationScoped
public class SupabaseStorageService {

    @ConfigProperty(name = "supabase.bucket.videos")
    String bucket;

    @ConfigProperty(name = "supabase.url")
    String supabaseUrl;

    @ConfigProperty(name = "supabase.secret.key")
    Optional<String> secretKey;

    @ConfigProperty(name = "supabase.bucket.profile-images")
    String profileImagesBucket;

    @ConfigProperty(name = "supabase.bucket.match-reports", defaultValue = "match-reports")
    String matchReportsBucket;

    private volatile long privateVideoBucketVerifiedUntil;
    private volatile String privateVideoBucketVerifiedName;

    /**
     * Fail closed if the configured video bucket has drifted from the private,
     * size-limited, video-only baseline. Successful checks are cached for 30s.
     */
    public void verifyPrivateVideoBucket(String targetBucket) {
        long now = System.currentTimeMillis();
        if (targetBucket != null && targetBucket.equals(privateVideoBucketVerifiedName)
                && now < privateVideoBucketVerifiedUntil) return;
        synchronized (this) {
            now = System.currentTimeMillis();
            if (targetBucket != null && targetBucket.equals(privateVideoBucketVerifiedName)
                    && now < privateVideoBucketVerifiedUntil) return;
            try {
                HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
                HttpRequest request = authorizedRequest(supabaseUrl + "/storage/v1/bucket/" + targetBucket)
                        .timeout(Duration.ofSeconds(10)).GET().build();
                HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
                if (response.statusCode() != 200) {
                    throw new IllegalStateException("Unable to verify private video bucket: HTTP " + response.statusCode());
                }
                JsonNode info = new ObjectMapper().readTree(response.body());
                if (info.path("public").asBoolean(true)
                        || info.path("file_size_limit").asLong(-1L) != 10L * 1024L * 1024L) {
                    throw new IllegalStateException("Video bucket must be private and enforce a 10 MiB limit.");
                }
                Set<String> allowed = new java.util.HashSet<>();
                JsonNode mimeTypes = info.path("allowed_mime_types");
                if (mimeTypes.isArray()) mimeTypes.forEach(value -> allowed.add(value.asText()));
                if (!allowed.equals(Set.of("video/mp4", "video/quicktime", "video/webm", "video/x-msvideo"))) {
                    throw new IllegalStateException("Video bucket MIME allow-list does not match the approved policy.");
                }
                privateVideoBucketVerifiedName = targetBucket;
                privateVideoBucketVerifiedUntil = now + 30_000L;
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("Private video bucket verification was interrupted.", exception);
            } catch (Exception exception) {
                if (exception instanceof IllegalStateException illegal) throw illegal;
                throw new IllegalStateException("Unable to verify private video bucket configuration.", exception);
            }
        }
    }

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

            if (response.statusCode() != 200 && response.statusCode() != 201) {
                throw new RuntimeException("Storage upload failed: HTTP " + response.statusCode());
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
        if (path == null || path.isBlank() || path.startsWith("/") || path.endsWith("/")
                || path.contains("//") || path.contains("..")
                || java.util.Arrays.stream(path.split("/", -1))
                        .anyMatch(segment -> segment.equals(".") || segment.equals(".."))) {
            throw new IllegalArgumentException("A normalized Storage object path is required.");
        }
        if (targetBucket == null || !targetBucket.matches("[A-Za-z0-9._-]{1,100}")) {
            throw new IllegalArgumentException("A valid Storage bucket is required.");
        }
        if (expiresInSeconds < 1 || expiresInSeconds > 60) {
            throw new IllegalArgumentException("Signed Storage URLs must expire within 60 seconds.");
        }
        try {
            HttpClient client = HttpClient.newHttpClient();
            HttpRequest request = authorizedRequest(
                    supabaseUrl + "/storage/v1/object/sign/" + targetBucket + "/" + path)
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString("{\"expiresIn\":" + expiresInSeconds + "}"))
                    .build();
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                throw new RuntimeException("Storage signed URL request failed: HTTP " + response.statusCode());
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
        if (path == null || path.isBlank() || path.startsWith("/") || path.endsWith("/")
                || path.contains("//") || path.matches("(?i)^https?://.*")
                || java.util.Arrays.stream(path.split("/", -1))
                        .anyMatch(segment -> segment.equals(".") || segment.equals(".."))) {
            throw new IllegalArgumentException("A normalized Storage object path is required.");
        }
        if (targetBucket == null || !targetBucket.matches("[A-Za-z0-9._-]{1,100}")) {
            throw new IllegalArgumentException("A valid Storage bucket is required.");
        }
        try {
            HttpClient client = HttpClient.newHttpClient();
            String deleteBody = "{\"prefixes\":[" + jsonString(path) + "]}";
            HttpRequest request = authorizedRequest(
                    supabaseUrl + "/storage/v1/object/" + targetBucket)
                    .header("Content-Type", "application/json")
                    .method("DELETE", HttpRequest.BodyPublishers.ofString(deleteBody))
                    .build();
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() == 404) return; // already absent: idempotent success
            if (response.statusCode() == 400) {
                String errorCode = classifyStorageError(response.body());
                if ("OBJECT_NOT_FOUND".equals(errorCode)) return;
                if ("BUCKET_NOT_FOUND".equals(errorCode)
                        || "AUTH_OR_PERMISSION".equals(errorCode)
                        || "INVALID_OBJECT_PATH".equals(errorCode)) {
                    throw new RuntimeException("Storage delete failed: HTTP 400 " + errorCode);
                }
                // A few Storage gateways return a generic 400 for an absent object.
                // Confirm the bucket still exists, then confirm object absence with
                // an authenticated GET before treating the operation as idempotent.
                verifyStorageBucketExists(targetBucket);
                verifyObjectNotFound(path, targetBucket);
                return;
            }
            if (response.statusCode() != 200 && response.statusCode() != 204) {
                throw new RuntimeException("Storage delete failed: HTTP " + response.statusCode());
            }
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    private String jsonString(String value) {
        StringBuilder escaped = new StringBuilder(value.length() + 2).append('"');
        for (int i = 0; i < value.length(); i++) {
            char ch = value.charAt(i);
            switch (ch) {
                case '"' -> escaped.append("\\\"");
                case '\\' -> escaped.append("\\\\");
                case '\b' -> escaped.append("\\b");
                case '\f' -> escaped.append("\\f");
                case '\n' -> escaped.append("\\n");
                case '\r' -> escaped.append("\\r");
                case '\t' -> escaped.append("\\t");
                default -> {
                    if (ch < 0x20) escaped.append(String.format("\\u%04x", (int) ch));
                    else escaped.append(ch);
                }
            }
        }
        return escaped.append('"').toString();
    }

    private void verifyStorageBucketExists(String targetBucket) {
        try {
            HttpRequest request = authorizedRequest(supabaseUrl + "/storage/v1/bucket/" + targetBucket)
                    .timeout(Duration.ofSeconds(10)).GET().build();
            HttpResponse<String> response = HttpClient.newHttpClient()
                    .send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                throw new IllegalStateException("Storage bucket existence could not be confirmed: HTTP "
                        + response.statusCode());
            }
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Storage bucket verification was interrupted.", exception);
        } catch (Exception exception) {
            if (exception instanceof IllegalStateException illegal) throw illegal;
            throw new IllegalStateException("Unable to verify Storage bucket existence.", exception);
        }
    }

    private String classifyStorageError(String body) {
        if (body == null || body.isBlank()) return "UNKNOWN_RESPONSE";
        String normalized = body.toLowerCase(java.util.Locale.ROOT);
        if (normalized.contains("bucket") && (normalized.contains("not found") || normalized.contains("does not exist"))) {
            return "BUCKET_NOT_FOUND";
        }
        if (normalized.contains("object not found") || normalized.contains("no such key")
                || normalized.contains("object does not exist") || normalized.contains("not_found")
                || (normalized.contains("not found") && !normalized.contains("bucket"))) {
            return "OBJECT_NOT_FOUND";
        }
        if (normalized.contains("unauthorized") || normalized.contains("invalid jwt")
                || normalized.contains("invalid api key") || normalized.contains("permission denied")) {
            return "AUTH_OR_PERMISSION";
        }
        if (normalized.contains("invalid key") || normalized.contains("invalid path")
                || normalized.contains("invalid object name")) {
            return "INVALID_OBJECT_PATH";
        }
        return "OTHER";
    }

    public record StorageObjectLocation(String bucket, String objectPath) {}

    /**
     * Resolve a stored Supabase Storage URL back to its bucket/path so derivatives
     * can share the source asset's deletion lifecycle. External URLs are ignored.
     */
    public Optional<StorageObjectLocation> parseStorageObjectLocation(String value) {
        if (value == null || value.isBlank()) return Optional.empty();
        try {
            URI base = URI.create(supabaseUrl);
            URI candidate = value.startsWith("/") ? base.resolve(value) : URI.create(value);
            if (!java.util.Objects.equals(base.getHost(), candidate.getHost())
                    || !java.util.Objects.equals(base.getScheme(), candidate.getScheme())
                    || effectivePort(base) != effectivePort(candidate)) return Optional.empty();
            Matcher matcher = Pattern.compile("^/storage/v1/object/(?:public/|sign/|authenticated/)?([^/]+)/(.+)$")
                    .matcher(candidate.getPath());
            if (!matcher.matches()) return Optional.empty();
            String bucketName = matcher.group(1);
            String objectPath = matcher.group(2);
            if (bucketName.isBlank() || !bucketName.matches("[A-Za-z0-9._-]{1,100}") || objectPath.isBlank() || objectPath.startsWith("/")
                    || objectPath.contains("..") || objectPath.matches("(?i)^https?://.*")) return Optional.empty();
            return Optional.of(new StorageObjectLocation(bucketName, objectPath));
        } catch (RuntimeException invalidUrl) {
            return Optional.empty();
        }
    }

    private String encodeObjectPath(String path) {
        return java.util.Arrays.stream(path.split("/", -1))
                .map(segment -> URLEncoder.encode(segment, StandardCharsets.UTF_8).replace("+", "%20"))
                .collect(java.util.stream.Collectors.joining("/"));
    }

    private int effectivePort(URI uri) {
        if (uri.getPort() >= 0) return uri.getPort();
        return "https".equalsIgnoreCase(uri.getScheme()) ? 443 : 80;
    }

    /** A private object must not be retrievable without an authenticated Storage request. */
    public void verifyAnonymousObjectAccessDenied(String path, String targetBucket) {
        try {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(supabaseUrl + "/storage/v1/object/" + targetBucket + "/" + encodeObjectPath(path)))
                    .timeout(Duration.ofSeconds(10))
                    .GET().build();
            HttpResponse<String> response = HttpClient.newHttpClient()
                    .send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 401 && response.statusCode() != 403 && response.statusCode() != 404) {
                throw new IllegalStateException("Private Storage object is unexpectedly accessible without authorization: HTTP "
                        + response.statusCode());
            }
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Anonymous Storage access verification was interrupted.", exception);
        } catch (Exception exception) {
            if (exception instanceof IllegalStateException illegal) throw illegal;
            throw new IllegalStateException("Unable to verify anonymous Storage access.", exception);
        }
    }

    /** Confirms cleanup through the Storage API, never by deleting Storage metadata in SQL. */
    public void verifyObjectNotFound(String path, String targetBucket) {
        try {
            HttpRequest request = authorizedRequest(
                    supabaseUrl + "/storage/v1/object/" + targetBucket + "/" + encodeObjectPath(path))
                    .timeout(Duration.ofSeconds(10)).GET().build();
            HttpResponse<String> response = HttpClient.newHttpClient()
                    .send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 404) {
                throw new IllegalStateException("Storage object cleanup was not confirmed: HTTP " + response.statusCode());
            }
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Storage cleanup verification was interrupted.", exception);
        } catch (Exception exception) {
            if (exception instanceof IllegalStateException illegal) throw illegal;
            throw new IllegalStateException("Unable to verify Storage object cleanup.", exception);
        }
    }

    /**
     * Lists all objects in a bucket through the Storage API. Folder entries are
     * traversed recursively; only object paths are returned, never URLs or metadata.
     * This is used by a disabled-by-default reconciliation job, not by request paths.
     */
    public List<String> listBucketObjects(String targetBucket) {
        java.util.Set<String> paths = new java.util.LinkedHashSet<>();
        java.util.Set<String> visitedPrefixes = new java.util.HashSet<>();
        listBucketObjects(targetBucket, "", paths, visitedPrefixes);
        return List.copyOf(paths);
    }

    private void listBucketObjects(String targetBucket, String prefix,
                                   java.util.Set<String> paths, java.util.Set<String> visitedPrefixes) {
        if (!visitedPrefixes.add(prefix)) return;
        try {
            HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
            int offset = 0;
            final int limit = 1000;
            while (true) {
                Map<String, Object> sortBy = Map.of("column", "name", "order", "asc");
                Map<String, Object> payload = Map.of("prefix", prefix, "limit", limit, "offset", offset, "sortBy", sortBy);
                String body = new ObjectMapper().writeValueAsString(payload);
                HttpRequest request = authorizedRequest(
                        supabaseUrl + "/storage/v1/object/list/" + targetBucket)
                        .header("Content-Type", "application/json")
                        .timeout(Duration.ofSeconds(20))
                        .POST(HttpRequest.BodyPublishers.ofString(body)).build();
                HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
                if (response.statusCode() != 200) {
                    throw new IllegalStateException("Storage object listing failed: HTTP " + response.statusCode());
                }
                JsonNode entries = new ObjectMapper().readTree(response.body());
                if (!entries.isArray()) throw new IllegalStateException("Storage object listing returned an invalid payload.");
                int count = entries.size();
                for (JsonNode entry : entries) {
                    String name = entry.path("name").asText("");
                    if (name.isBlank() || name.contains("..") || name.startsWith("/")) continue;
                    String path = prefix + name;
                    if (entry.path("id").isMissingNode() || entry.path("id").isNull()) {
                        listBucketObjects(targetBucket, path.endsWith("/") ? path : path + "/", paths, visitedPrefixes);
                    } else {
                        paths.add(path);
                    }
                }
                if (count < limit) break;
                offset += count;
            }
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Storage object listing was interrupted.", exception);
        } catch (Exception exception) {
            if (exception instanceof IllegalStateException illegal) throw illegal;
            throw new IllegalStateException("Unable to reconcile Storage object listing.", exception);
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
