package com.mvpiq.service;

import jakarta.enterprise.context.ApplicationScoped;
import org.eclipse.microprofile.config.inject.ConfigProperty;

import java.io.File;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

@ApplicationScoped
public class SupabaseStorageService {

    @ConfigProperty(name = "supabase.bucket.videos")
    String bucket;

    @ConfigProperty(name = "supabase.url")
    String supabaseUrl;

    @ConfigProperty(name = "supabase.service.key")
    String serviceKey;

    @ConfigProperty(name = "supabase.bucket.profile-images")
    String profileImagesBucket;

    public String uploadVideo(File file, String path) {
        return uploadVideo(file, path, "video/mp4");
    }

    public String uploadVideo(File file, String path, String contentType) {
        try {

            HttpClient client = HttpClient.newHttpClient();

            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(supabaseUrl + "/storage/v1/object/" + bucket + "/" + path))
                    .header("Authorization", "Bearer " + serviceKey)
                    .header("apikey", serviceKey)
                    .header("Content-Type", contentType == null ? "video/mp4" : contentType)
                    .PUT(HttpRequest.BodyPublishers.ofFile(file.toPath()))
                    .build();

            HttpResponse<String> response =
                    client.send(request, HttpResponse.BodyHandlers.ofString());

            if (response.statusCode() != 200) {
                throw new RuntimeException("Upload failed: " + response.body());
            }

            return supabaseUrl + "/storage/v1/object/public/" + bucket + "/" + path;

        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    public void deleteVideo(String path) {
        try {
            HttpClient client = HttpClient.newHttpClient();
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(supabaseUrl + "/storage/v1/object/" + bucket + "/" + path))
                    .header("Authorization", "Bearer " + serviceKey)
                    .header("apikey", serviceKey)
                    .DELETE().build();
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

            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(supabaseUrl + "/storage/v1/object/" + profileImagesBucket + "/" + path))
                    .header("Authorization", "Bearer " + serviceKey)
                    .header("apikey", serviceKey)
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
}