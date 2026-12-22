package com.mvpiq.resource;

import com.mvpiq.dto.ApiResponse;
import com.mvpiq.dto.LoginDTO;
import com.mvpiq.dto.LoginResponseDTO;
import com.mvpiq.dto.RegisterDTO;
import com.mvpiq.model.User;
import com.mvpiq.service.AuthService;
import com.mvpiq.service.AuthRateLimitService;
import org.eclipse.microprofile.jwt.JsonWebToken;
import java.util.UUID;
import jakarta.annotation.security.DenyAll;
import jakarta.annotation.security.PermitAll;
import io.quarkus.security.Authenticated;
import jakarta.enterprise.context.RequestScoped;
import jakarta.inject.Inject;
import jakarta.ws.rs.*;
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

    @POST
    @PermitAll
    @Path("/auth/register")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    public Response register(RegisterDTO dto) {
        rateLimitService.check("register", dto.getEmail(), 5, 3600);
        LoginResponseDTO response = authService.register(dto);
        rateLimitService.clear("register", dto.getEmail());
        ApiResponse<LoginResponseDTO> apiResponse = ApiResponse.success(response, "User registered successfully");
        return Response.ok(apiResponse).build();
    }

    @POST
    @PermitAll
    @Path("/auth/login")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    public Response login(LoginDTO dto) {

        rateLimitService.check("login", dto.getEmail(), 10, 900);
        LoginResponseDTO response = authService.login(dto);
        rateLimitService.clear("login", dto.getEmail());
        ApiResponse<LoginResponseDTO> apiResponse = ApiResponse.success(response, "Login successful");
        return Response.ok(apiResponse).build();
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
