package com.mvpiq.resource;

import com.mvpiq.dto.ApiResponse;
import com.mvpiq.dto.LoginDTO;
import com.mvpiq.dto.LoginResponseDTO;
import com.mvpiq.dto.RegisterDTO;
import com.mvpiq.dto.EmailRequestDTO;
import com.mvpiq.dto.EmailCodeRequestDTO;
import com.mvpiq.dto.PasswordResetRequestDTO;
import com.mvpiq.model.User;
import com.mvpiq.service.AuthService;
import com.mvpiq.service.AuthRateLimitService;
import org.eclipse.microprofile.jwt.JsonWebToken;
import java.util.UUID;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.HttpHeaders;
import io.vertx.core.http.HttpServerRequest;
import com.mvpiq.service.ClientIpResolver;
import jakarta.annotation.security.DenyAll;
import jakarta.annotation.security.PermitAll;
import io.quarkus.security.Authenticated;
import jakarta.enterprise.context.RequestScoped;
import jakarta.inject.Inject;
import jakarta.ws.rs.*;
import jakarta.validation.Valid;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

@Path("/api")
@RequestScoped
@DenyAll
public class AuthResource {

    @Inject
    AuthService authService;

    @Inject
    AuthRateLimitService rateLimitService;

    @Inject
    JsonWebToken jwt;

    @Inject
    ClientIpResolver clientIpResolver;

    @Context
    HttpHeaders requestHeaders;

    @Context
    HttpServerRequest httpRequest;

    @POST
    @PermitAll
    @Path("/auth/register")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    public Response register(@Valid RegisterDTO dto) {
        String clientIp = clientIpResolver.resolve(requestHeaders.getRequestHeader("X-Forwarded-For"),
                httpRequest.remoteAddress().host());
        rateLimitService.check("register-email", dto.getEmail(), 5, 3600);
        rateLimitService.check("register-ip", clientIp, 10, 3600);
        LoginResponseDTO response = authService.register(dto);
        rateLimitService.clear("register-email", dto.getEmail());
        ApiResponse<LoginResponseDTO> apiResponse = ApiResponse.success(response, "User registered successfully");
        return Response.ok(apiResponse).build();
    }

    @POST
    @PermitAll
    @Path("/auth/login")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    public Response login(LoginDTO dto) {

        String clientIp = clientIpResolver.resolve(requestHeaders.getRequestHeader("X-Forwarded-For"),
                httpRequest.remoteAddress().host());
        rateLimitService.check("login-email", dto.getEmail(), 10, 900);
        rateLimitService.check("login-ip", clientIp, 60, 900);
        LoginResponseDTO response = authService.login(dto);
        rateLimitService.clear("login-email", dto.getEmail());
        ApiResponse<LoginResponseDTO> apiResponse = ApiResponse.success(response, "Login successful");
        return Response.ok(apiResponse).build();
    }

    @POST
    @PermitAll
    @Path("/auth/verify-email")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    public Response verifyEmail(@Valid EmailCodeRequestDTO dto) {
        String clientIp = clientIpResolver.resolve(requestHeaders.getRequestHeader("X-Forwarded-For"),
                httpRequest.remoteAddress().host());
        rateLimitService.check("verify-email", dto.getEmail(), 10, 900);
        rateLimitService.check("verify-email-ip", clientIp, 20, 900);
        authService.verifyEmail(dto.getEmail(), dto.getCode());
        rateLimitService.clear("verify-email", dto.getEmail());
        return Response.ok(ApiResponse.success(null, "Email verified successfully")).build();
    }

    @POST
    @PermitAll
    @Path("/auth/resend-verification")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    public Response resendVerification(@Valid EmailRequestDTO dto) {
        String clientIp = clientIpResolver.resolve(requestHeaders.getRequestHeader("X-Forwarded-For"),
                httpRequest.remoteAddress().host());
        rateLimitService.check("resend-verification-email", dto.getEmail(), 3, 3600);
        rateLimitService.check("resend-verification-ip", clientIp, 10, 3600);
        authService.resendVerification(dto.getEmail());
        return Response.ok(ApiResponse.success(null, "If the account requires verification, a code has been sent")).build();
    }

    @POST
    @PermitAll
    @Path("/auth/password/forgot")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    public Response forgotPassword(@Valid EmailRequestDTO dto) {
        String clientIp = clientIpResolver.resolve(requestHeaders.getRequestHeader("X-Forwarded-For"),
                httpRequest.remoteAddress().host());
        rateLimitService.check("password-reset-email", dto.getEmail(), 3, 3600);
        rateLimitService.check("password-reset-ip", clientIp, 10, 3600);
        authService.requestPasswordReset(dto.getEmail());
        return Response.ok(ApiResponse.success(null, "If the account exists, a reset code has been sent")).build();
    }

    @POST
    @PermitAll
    @Path("/auth/password/reset")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    public Response resetPassword(@Valid PasswordResetRequestDTO dto) {
        String clientIp = clientIpResolver.resolve(requestHeaders.getRequestHeader("X-Forwarded-For"),
                httpRequest.remoteAddress().host());
        rateLimitService.check("password-reset-confirm", dto.getEmail(), 10, 900);
        rateLimitService.check("password-reset-confirm-ip", clientIp, 20, 900);
        authService.resetPassword(dto.getEmail(), dto.getCode(), dto.getNewPassword());
        rateLimitService.clear("password-reset-confirm", dto.getEmail());
        return Response.ok(ApiResponse.success(null, "Password updated successfully")).build();
    }

    @POST
    @Authenticated
    @Path("/auth/logout")
    @Produces(MediaType.APPLICATION_JSON)
    public Response logout() {
        authService.logout(jwt.getTokenID(), UUID.fromString(jwt.getSubject()), jwt.getExpirationTime());
        ApiResponse<Void> apiResponse = ApiResponse.success(null, "Logout successful");
        return Response.ok(apiResponse).build();
    }
}
