package com.mvpiq.service;

import com.mvpiq.model.EmailActionToken;
import com.mvpiq.model.User;
import com.mvpiq.repositories.EmailActionTokenRepository;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.HexFormat;
import java.util.UUID;

@ApplicationScoped
public class EmailActionTokenService {
    public static final String EMAIL_VERIFICATION = "EMAIL_VERIFICATION";
    public static final String PASSWORD_RESET = "PASSWORD_RESET";
    private static final SecureRandom RANDOM = new SecureRandom();

    @Inject EmailActionTokenRepository repository;

    @Transactional
    public String issue(User user, String purpose, Duration validity) {
        if (user == null || user.getId() == null) throw new IllegalArgumentException("A persisted user is required");
        if (!EMAIL_VERIFICATION.equals(purpose) && !PASSWORD_RESET.equals(purpose))
            throw new IllegalArgumentException("Unsupported email action purpose");
        if (validity == null || validity.isNegative() || validity.isZero())
            throw new IllegalArgumentException("A positive token validity is required");

        OffsetDateTime now = OffsetDateTime.now();
        repository.invalidateOpen(user.getId(), purpose, now);
        byte[] bytes = new byte[4];
        RANDOM.nextBytes(bytes);
        long value = Integer.toUnsignedLong(java.nio.ByteBuffer.wrap(bytes).getInt()) % 100_000_000L;
        String rawToken = String.format(java.util.Locale.ROOT, "%08d", value);
        EmailActionToken token = EmailActionToken.builder()
                .user(user)
                .purpose(purpose)
                .tokenHash(hash(rawToken))
                .expiresAt(now.plus(validity))
                .build();
        repository.persist(token);
        return rawToken;
    }

    @Transactional
    public boolean consume(User user, String purpose, String rawToken) {
        if (user == null || user.getId() == null || rawToken == null || !rawToken.matches("\\d{8}"))
            return false;
        OffsetDateTime now = OffsetDateTime.now();
        EmailActionToken token = repository.findValid(user.getId(), purpose, hash(rawToken), now);
        if (token == null) return false;
        token.setConsumedAt(now);
        return true;
    }

    @Transactional
    public void invalidateAll(UUID userId, String purpose) {
        if (userId != null) repository.invalidateOpen(userId, purpose, OffsetDateTime.now());
    }

    static String hash(String rawToken) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(rawToken.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (Exception exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }
}
