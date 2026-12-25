package com.mvpiq.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.ws.rs.ServiceUnavailableException;
import org.eclipse.microprofile.config.inject.ConfigProperty;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@ApplicationScoped
public class EmailDeliveryService {
    private static final URI BREVO_SEND_URI = URI.create("https://api.brevo.com/v3/smtp/email");
    private static final String DISABLED_API_KEY = "__DISABLED__";
    private static final HttpClient HTTP_CLIENT = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .build();

    @Inject ObjectMapper objectMapper;

    @ConfigProperty(name = "app.email.enabled", defaultValue = "false")
    boolean enabled;

    @ConfigProperty(name = "app.email.from", defaultValue = "disabled@example.invalid")
    String from;

    @ConfigProperty(name = "app.email.from-name", defaultValue = "MVPiQ Hoops")
    String fromName;

    // Optional tolerates an explicitly empty BREVO_API_KEY in CI/hosting environments.
    @ConfigProperty(name = "app.email.api-key")
    Optional<String> apiKey = Optional.empty();

    public boolean isEnabled() {
        return enabled
                && from != null && !from.isBlank()
                && !"disabled@example.invalid".equalsIgnoreCase(from.trim())
                && fromName != null && !fromName.isBlank()
                && apiKey.filter(value -> !value.isBlank() && !DISABLED_API_KEY.equals(value.trim())).isPresent();
    }

    public void requireConfigured() {
        if (!isEnabled()) {
            throw new ServiceUnavailableException("Email delivery is not configured");
        }
    }

    public void send(String recipient, String subject, String body) {
        requireConfigured();
        Map<String, Object> payload = Map.of(
                "sender", Map.of("name", fromName, "email", from),
                "to", List.of(Map.of("email", recipient)),
                "subject", subject,
                "textContent", body
        );

        final String json;
        try {
            json = objectMapper.writeValueAsString(payload);
        } catch (JsonProcessingException e) {
            throw new ServiceUnavailableException("Unable to prepare email message");
        }

        HttpRequest request = HttpRequest.newBuilder(BREVO_SEND_URI)
                .timeout(Duration.ofSeconds(20))
                .header("accept", "application/json")
                .header("content-type", "application/json")
                .header("api-key", apiKey.orElseThrow())
                .POST(HttpRequest.BodyPublishers.ofString(json))
                .build();

        try {
            HttpResponse<Void> response = HTTP_CLIENT.send(request, HttpResponse.BodyHandlers.discarding());
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw new ServiceUnavailableException("Transactional email provider rejected the message");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ServiceUnavailableException("Email delivery was interrupted");
        } catch (IOException e) {
            throw new ServiceUnavailableException("Email delivery is temporarily unavailable");
        }
    }

    public void sendVerification(String recipient, String code) {
        send(recipient, "Verifica il tuo indirizzo email — MVPiQ Hoops",
                "Il tuo codice di verifica MVPiQ Hoops è: " + code
                        + "\n\nIl codice scade tra 24 ore. Se non hai richiesto la registrazione, ignora questo messaggio.");
    }

    public void sendPasswordReset(String recipient, String code) {
        send(recipient, "Reimposta la password — MVPiQ Hoops",
                "Il codice per reimpostare la password MVPiQ Hoops è: " + code
                        + "\n\nIl codice scade tra 60 minuti. Se non hai richiesto il reset, ignora questo messaggio.");
    }
}
