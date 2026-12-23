package com.mvpiq.security;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.mockito.InjectMock;
import io.quarkus.test.security.TestSecurity;

import java.util.UUID;

import static org.mockito.Mockito.when;
import io.restassured.RestAssured;
import org.junit.jupiter.api.Test;


@QuarkusTest
class AuthorizationHttpTest {

    @InjectMock
    RoleBasedSecurityService securityService;

    @Test
    void publicHealthEndpointRemainsAccessibleWithDefaultDenyEnabled() {
        RestAssured.given()
                .when().get("/health")
                .then().statusCode(200);
    }

    @Test
    void logoutRequiresAnAuthenticatedToken() {
        RestAssured.given()
                .when().post("/api/auth/logout")
                .then().statusCode(401);
    }

    @Test
    void protectedNavigationEndpointRejectsAnonymousRequests() {
        RestAssured.given()
                .when().get("/api/navigation/sections/all")
                .then().statusCode(401);
    }

    @Test
    @TestSecurity(user = "player-test", roles = {"PLAYER"})
    void playerCannotReadAdminOnlyNavigationCatalogue() {
        RestAssured.given()
                .when().get("/api/navigation/sections/all")
                .then().statusCode(403);
    }
    @Test
    @TestSecurity(user = "player-test", roles = {"PLAYER"})
    void playerCannotReadAnotherPlayersJournal() {
        UUID authenticatedUserId = UUID.randomUUID();
        UUID anotherPlayerId = UUID.randomUUID();
        when(securityService.getCurrentUserId()).thenReturn(authenticatedUserId);

        RestAssured.given()
                .when().get("/api/players/{playerId}/journal", anotherPlayerId)
                .then().statusCode(403);
    }

}
