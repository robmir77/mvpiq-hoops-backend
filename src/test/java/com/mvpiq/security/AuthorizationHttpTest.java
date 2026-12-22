package com.mvpiq.security;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.mockito.InjectMock;
import com.mvpiq.security.RoleBasedSecurityService;

import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import io.quarkus.test.security.TestSecurity;
import io.restassured.RestAssured;
import org.junit.jupiter.api.Test;


@QuarkusTest
class AuthorizationHttpTest {

    @InjectMock
    RoleBasedSecurityService securityService;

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
        when(securityService.isOwner(any(UUID.class))).thenReturn(false);
        when(securityService.hasRole(com.mvpiq.enums.UserRole.ADMIN)).thenReturn(false);

        RestAssured.given()
                .when().get("/api/players/{playerId}/journal", UUID.randomUUID())
                .then().statusCode(403);
    }

}
