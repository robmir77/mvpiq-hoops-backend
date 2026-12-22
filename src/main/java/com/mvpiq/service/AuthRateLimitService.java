package com.mvpiq.service;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import jakarta.transaction.Transactional;
import jakarta.ws.rs.TooManyRequestsException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Locale;

@ApplicationScoped
public class AuthRateLimitService {
    @Inject EntityManager entityManager;

    @Transactional(dontRollbackOn = TooManyRequestsException.class)
    public void check(String action, String identifier, int maxAttempts, int windowSeconds) {
        if (identifier == null || identifier.isBlank()) {
            throw new jakarta.ws.rs.BadRequestException("An account identifier is required");
        }
        if (maxAttempts < 1 || windowSeconds < 1) throw new IllegalArgumentException("Invalid rate limit policy");
        // Bound table growth from identifiers that never authenticate successfully.
        entityManager.createNativeQuery("DELETE FROM auth_rate_limits WHERE window_started_at < NOW() - INTERVAL '1 day'")
                .executeUpdate();
        String bucket = digest(action + ":" + identifier.trim().toLowerCase(Locale.ROOT));
        Object result = entityManager.createNativeQuery("""
                INSERT INTO auth_rate_limits (bucket_key, window_started_at, attempts, blocked_until)
                VALUES (:bucket, NOW(), 1, NULL)
                ON CONFLICT (bucket_key) DO UPDATE SET
                    window_started_at = CASE
                        WHEN auth_rate_limits.window_started_at <= NOW() - make_interval(secs => :windowSeconds)
                        THEN NOW() ELSE auth_rate_limits.window_started_at END,
                    attempts = CASE
                        WHEN auth_rate_limits.window_started_at <= NOW() - make_interval(secs => :windowSeconds)
                        THEN 1 ELSE auth_rate_limits.attempts + 1 END,
                    blocked_until = CASE
                        WHEN (CASE
                            WHEN auth_rate_limits.window_started_at <= NOW() - make_interval(secs => :windowSeconds)
                            THEN 1 ELSE auth_rate_limits.attempts + 1 END) >= :maxAttempts
                        THEN NOW() + make_interval(secs => :windowSeconds)
                        ELSE NULL END
                RETURNING blocked_until
                """).setParameter("bucket", bucket).setParameter("windowSeconds", windowSeconds)
                .setParameter("maxAttempts", maxAttempts).getSingleResult();
        Instant blocked = result instanceof Timestamp ts ? ts.toInstant()
                : result instanceof java.time.OffsetDateTime odt ? odt.toInstant() : null;
        if (blocked != null && blocked.isAfter(Instant.now())) {
            throw new TooManyRequestsException("Too many authentication attempts. Try again later.");
        }
    }

    @Transactional
    public void clear(String action, String identifier) {
        if (identifier == null || identifier.isBlank()) return;
        entityManager.createNativeQuery("DELETE FROM auth_rate_limits WHERE bucket_key = :bucket")
                .setParameter("bucket", digest(action + ":" + identifier.trim().toLowerCase(Locale.ROOT)))
                .executeUpdate();
    }

    private String digest(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception ex) {
            throw new IllegalStateException("Unable to create rate-limit key", ex);
        }
    }
}