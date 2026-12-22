package com.mvpiq.resource;

import com.mvpiq.dto.LoginDTO;
import com.mvpiq.service.AuthService;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.mockito.InjectMock;
import io.restassured.RestAssured;
import jakarta.ws.rs.NotAuthorizedException;
import org.junit.jupiter.api.Test;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@QuarkusTest
class AuthResourceAuthenticationTest {

    @InjectMock
    AuthService authService;

    @Test
    void invalidCredentialsAreReturnedAsHttp401() {
        when(authService.login(any(LoginDTO.class)))
                .thenThrow(new NotAuthorizedException("Invalid credentials"));

        RestAssured.given()
                .contentType("application/json")
                .body("{\"email\":\"player@example.invalid\",\"password\":\"wrong-password\"}")
                .when()
                .post("/api/auth/login")
                .then()
                .statusCode(401);
    }
}
