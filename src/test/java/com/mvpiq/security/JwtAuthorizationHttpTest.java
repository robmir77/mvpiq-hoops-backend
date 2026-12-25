package com.mvpiq.security;

import com.mvpiq.enums.UserRole;
import com.mvpiq.model.Role;
import com.mvpiq.model.User;
import com.mvpiq.model.UserRoleAssignment;
import com.mvpiq.repositories.RevokedAccessTokenRepository;
import com.mvpiq.repositories.UserRepository;
import com.mvpiq.repositories.UserRoleRepository;
import com.mvpiq.service.TokenService;
import com.mvpiq.service.NavigationService;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import io.quarkus.test.junit.mockito.InjectMock;
import io.quarkus.test.common.QuarkusTestResource;
import io.restassured.RestAssured;
import io.smallrye.jwt.build.Jwt;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@QuarkusTest
@QuarkusTestResource(JwtTestResource.class)
class JwtAuthorizationHttpTest {

    private static final UUID PLAYER_ID = UUID.fromString("6d66b64e-39d5-4e8d-ae3b-4b9d1c7d21d1");

    @InjectMock
    UserRoleRepository userRoleRepository;

    @InjectMock
    RevokedAccessTokenRepository revokedAccessTokenRepository;

    @InjectMock
    UserRepository userRepository;

    @Inject
    TokenService tokenService;

    @InjectMock
    NavigationService navigationService;

    @BeforeEach
    void configureAuthoritativePlayerRole() {
        Role playerRole = new Role();
        playerRole.setCode("PLAYER");
        UserRoleAssignment assignment = new UserRoleAssignment();
        assignment.setRole(playerRole);

        when(userRoleRepository.findByUserId(any(UUID.class))).thenAnswer(invocation ->
                PLAYER_ID.equals(invocation.getArgument(0)) ? List.of(assignment) : List.of());
        when(revokedAccessTokenRepository.existsByJti(any(String.class))).thenReturn(false);

        User activeAccount = new User();
        activeAccount.setId(PLAYER_ID);
        activeAccount.setUsername("jwt-test-player");
        activeAccount.setEmail("jwt-test-player@example.invalid");
        activeAccount.setStatus("ACTIVE");
        when(userRepository.findById(PLAYER_ID)).thenReturn(activeAccount);

        when(navigationService.getAccessibleSections(UserRole.PLAYER)).thenReturn(List.of());
    }

    @Test
    void tokenIssuedByTokenServiceIsAcceptedByProtectedResource() {
        String token = tokenService.issueAccessToken(PLAYER_ID, UserRole.PLAYER);

        RestAssured.given()
                .auth().oauth2(token)
                .header("X-Active-Role", "PLAYER")
                .when().get("/api/navigation/sections")
                .then().statusCode(200);
    }

    @Test
    void rejectsJwtWithInvalidSignature() {
        String token = signedToken(PLAYER_ID, "PLAYER");
        String[] parts = token.split("\\.");
        String signature = parts[2];
        char first = signature.charAt(0);
        String changedSignature = (first == 'a' ? "b" : "a") + signature.substring(1);
        String tampered = parts[0] + "." + parts[1] + "." + changedSignature;

        RestAssured.given()
                .auth().oauth2(tampered)
                .when().get("/api/navigation/sections/all")
                .then().statusCode(401);
    }

    @Test
    void databaseRoleOverridesElevatedRoleClaimInsideJwt() {
        String token = signedToken(PLAYER_ID, "ADMIN");

        RestAssured.given()
                .auth().oauth2(token)
                .when().get("/api/navigation/sections/all")
                .then().statusCode(403);
    }

    @Test
    void validSignedJwtCanAccessItsAssignedRoleNavigation() {
        String token = signedToken(PLAYER_ID, "ADMIN");

        RestAssured.given()
                .auth().oauth2(token)
                .header("X-Active-Role", "PLAYER")
                .when().get("/api/navigation/sections")
                .then().statusCode(200);
    }

    private String signedToken(UUID subject, String claimedRole) {
        return Jwt.issuer("mvpiq-hoops")
                .subject(subject.toString())
                .groups(claimedRole)
                .expiresAt(Instant.now().plusSeconds(300))
                .sign();
    }
}
