package com.mvpiq.service;

import com.mvpiq.enums.UserRole;
import io.smallrye.jwt.build.Jwt;
import jakarta.enterprise.context.ApplicationScoped;

import java.util.UUID;

/**
 * Issues MVPiQ access tokens.
 *
 * The issuer, RSA signing configuration, role claim and one-hour lifetime are
 * intentionally kept compatible with existing mobile clients and RBAC mapping.
 */
@ApplicationScoped
public class TokenService {

    public static final String ISSUER = "mvpiq-hoops";
    public static final long ACCESS_TOKEN_LIFETIME_SECONDS = 3600L;

    public String issueAccessToken(UUID userId, UserRole role) {
        if (userId == null || role == null) {
            throw new IllegalArgumentException("User ID and role are required to issue an access token");
        }

        return Jwt.issuer(ISSUER)
                .subject(userId.toString())
                .claim("role", role.name())
                .claim("jti", UUID.randomUUID().toString())
                .expiresIn(ACCESS_TOKEN_LIFETIME_SECONDS)
                .sign();
    }
}
