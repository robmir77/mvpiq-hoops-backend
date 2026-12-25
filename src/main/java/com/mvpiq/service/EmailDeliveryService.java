package com.mvpiq.service;

import io.quarkus.mailer.Mail;
import io.quarkus.mailer.Mailer;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.ws.rs.ServiceUnavailableException;
import org.eclipse.microprofile.config.inject.ConfigProperty;

@ApplicationScoped
public class EmailDeliveryService {
    @Inject Mailer mailer;

    @ConfigProperty(name = "app.email.enabled", defaultValue = "false")
    boolean enabled;

    @ConfigProperty(name = "app.email.from", defaultValue = "disabled@example.invalid")
    String from;

    @ConfigProperty(name = "quarkus.mailer.host", defaultValue = "localhost")
    String host;

    public boolean isEnabled() { return enabled && from != null && !from.isBlank()
                && !"disabled@example.invalid".equalsIgnoreCase(from.trim())
                && host != null && !host.isBlank() && !"localhost".equalsIgnoreCase(host.trim()); }

    public void requireConfigured() {
        if (!isEnabled())
            throw new ServiceUnavailableException("Email delivery is not configured");
    }

    public void send(String recipient, String subject, String body) {
        requireConfigured();
        mailer.send(Mail.withText(recipient, subject, body).setFrom(from));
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
