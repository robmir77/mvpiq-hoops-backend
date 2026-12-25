package com.mvpiq.resource;

import com.mvpiq.dto.LoginDTO;
import com.mvpiq.service.AuthRateLimitService;
import com.mvpiq.service.AuthService;
import com.mvpiq.service.ClientIpResolver;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.mockito.InjectMock;
import io.restassured.RestAssured;
import jakarta.ws.rs.NotAuthorizedException;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.never;

@QuarkusTest
class AuthResourceAuthenticationTest {

    @InjectMock
    AuthService authService;

    @InjectMock
    AuthRateLimitService authRateLimitService;

    @InjectMock
    ClientIpResolver clientIpResolver;

    @Test
    void invalidRegistrationPayloadIsRejectedBeforeCallingService() {
        when(clientIpResolver.resolve(any(), anyString())).thenReturn("127.0.0.1");
        RestAssured.given()
                .contentType("application/json")
                .body("{\"username\":\"x\",\"email\":\"not-an-email\",\"password\":\"short\"}")
                .when()
                .post("/api/auth/register")
                .then()
                .statusCode(400);
        verify(authService, never()).register(any());
    }

    @Test
    void validEmailVerificationCodeIsAcceptedByPublicEndpoint() {
        when(clientIpResolver.resolve(any(), anyString())).thenReturn("127.0.0.1");
        RestAssured.given()
                .contentType("application/json")
                .body("{\"email\":\"player@example.invalid\",\"code\":\"12345678\"}")
                .when()
                .post("/api/auth/verify-email")
                .then()
                .statusCode(200);
        verify(authService).verifyEmail("player@example.invalid", "12345678");
    }

    @Test
    void malformedEmailVerificationCodeIsRejectedBeforeServiceCall() {
        when(clientIpResolver.resolve(any(), anyString())).thenReturn("127.0.0.1");
        RestAssured.given()
                .contentType("application/json")
                .body("{\"email\":\"player@example.invalid\",\"code\":\"1234\"}")
                .when()
                .post("/api/auth/verify-email")
                .then()
                .statusCode(400);
        verify(authService, never()).verifyEmail(anyString(), anyString());
    }

    @Test
    void passwordRecoveryRequestUsesPublicEndpoint() {
        when(clientIpResolver.resolve(any(), anyString())).thenReturn("127.0.0.1");
        RestAssured.given()
                .contentType("application/json")
                .body("{\"email\":\"player@example.invalid\"}")
                .when()
                .post("/api/auth/password/forgot")
                .then()
                .statusCode(200);
        verify(authService).requestPasswordReset("player@example.invalid");
    }

    @Test
    void invalidCredentialsAreReturnedAsHttp401() {
        when(clientIpResolver.resolve(any(), anyString())).thenReturn("127.0.0.1");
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
