package com.mvpiq.security;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.security.TestSecurity;
import io.restassured.RestAssured;
import org.junit.jupiter.api.Test;

import static org.hamcrest.Matchers.is;

@QuarkusTest
class AuthorizationHttpTest {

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
}
