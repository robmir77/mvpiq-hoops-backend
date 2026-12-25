package com.mvpiq.service;

import com.mvpiq.model.EmailActionToken;
import com.mvpiq.model.User;
import com.mvpiq.repositories.EmailActionTokenRepository;
import com.mvpiq.security.PasswordUtils;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;

import java.security.SecureRandom;
import java.time.Duration;
import java.time.OffsetDateTime;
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
        repository.deleteOld(now.minusDays(30));
        repository.invalidateOpen(user.getId(), purpose, now);
        String rawToken = String.format(java.util.Locale.ROOT, "%08d", RANDOM.nextInt(100_000_000));
        EmailActionToken token = EmailActionToken.builder()
                .user(user)
                .purpose(purpose)
                .tokenHash(PasswordUtils.hashWithSaltString(rawToken))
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
        EmailActionToken token = repository.findValid(user.getId(), purpose, now);
        if (token == null || !PasswordUtils.verifyWithSaltString(rawToken, token.getTokenHash())) return false;
        token.setConsumedAt(now);
        return true;
    }

    @Transactional
    public void invalidateAll(UUID userId, String purpose) {
        if (userId != null) repository.invalidateOpen(userId, purpose, OffsetDateTime.now());
    }

}
