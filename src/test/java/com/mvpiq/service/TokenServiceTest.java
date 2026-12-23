package com.mvpiq.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mvpiq.enums.UserRole;
import com.mvpiq.security.JwtTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.common.QuarkusTestResource;
import jakarta.inject.Inject;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@QuarkusTest
@QuarkusTestResource(JwtTestResource.class)
class TokenServiceTest {

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    @Inject
    TokenService tokenService;

    @Test
    void issuesMvpIqAccessTokenWithCompatibleClaimsAndLifetime() throws Exception {
        UUID userId = UUID.randomUUID();
        long issuedAt = System.currentTimeMillis() / 1000;

        String token = tokenService.issueAccessToken(userId, UserRole.PLAYER);
        String[] parts = token.split("\\.");
        assertEquals(3, parts.length, "A signed JWT must have three segments");

        JsonNode claims = OBJECT_MAPPER.readTree(
                new String(Base64.getUrlDecoder().decode(parts[1]), StandardCharsets.UTF_8));

        assertEquals(TokenService.ISSUER, claims.path("iss").asText());
        assertEquals(userId.toString(), claims.path("sub").asText());
        assertEquals(UserRole.PLAYER.name(), claims.path("role").asText());
        assertDoesNotThrow(() -> UUID.fromString(claims.path("jti").asText()));

        long expiresAt = claims.path("exp").asLong();
        assertTrue(expiresAt > issuedAt, "Access token must expire in the future");
        assertTrue(expiresAt <= issuedAt + TokenService.ACCESS_TOKEN_LIFETIME_SECONDS + 5,
                "Access token lifetime must remain compatible with the configured one-hour lifetime");
    }

    @Test
    void refusesToIssueTokenWithoutSubjectOrRole() {
        assertAll(
                () -> assertThrows(IllegalArgumentException.class,
                        () -> tokenService.issueAccessToken(null, UserRole.PLAYER)),
                () -> assertThrows(IllegalArgumentException.class,
                        () -> tokenService.issueAccessToken(UUID.randomUUID(), null))
        );
    }
}
