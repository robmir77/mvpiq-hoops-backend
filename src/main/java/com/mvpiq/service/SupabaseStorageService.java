package com.mvpiq.service;

import jakarta.enterprise.context.ApplicationScoped;
import org.eclipse.microprofile.config.inject.ConfigProperty;

import java.io.File;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Optional;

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
