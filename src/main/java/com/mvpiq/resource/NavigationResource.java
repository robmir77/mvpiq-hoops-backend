package com.mvpiq.resource;

import com.mvpiq.dto.ApiResponse;
import com.mvpiq.enums.UserRole;
import com.mvpiq.service.NavigationService;
import io.quarkus.security.Authenticated;
import jakarta.annotation.security.RolesAllowed;
import jakarta.enterprise.context.RequestScoped;
import jakarta.inject.Inject;
import jakarta.ws.rs.*;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import java.util.List;

@Path("/api")
@RequestScoped
@Authenticated
public class NavigationResource {

    private static final String ACTIVE_ROLE_HEADER = "X-Active-Role";

    @Inject
    NavigationService navigationService;

    @GET
    @Path("/navigation/sections")
    @Produces(MediaType.APPLICATION_JSON)
    public Response getAccessibleSections(@HeaderParam(ACTIVE_ROLE_HEADER) String activeRoleCode) {
        UserRole activeRole = parseActiveRole(activeRoleCode);
        try {
            var sections = navigationService.getAccessibleSections(activeRole);
            ApiResponse<List<NavigationService.NavigationItem>> response =
                    ApiResponse.success(sections, "Navigation sections retrieved successfully");
            return Response.ok(response).build();
        } catch (ForbiddenException e) {
            return Response.status(Response.Status.FORBIDDEN)
                    .entity(ApiResponse.error("The selected role is not assigned to this account")).build();
        } catch (Exception e) {
            ApiResponse<Void> errorResponse = ApiResponse.error("Failed to retrieve navigation sections");
            return Response.status(Response.Status.INTERNAL_SERVER_ERROR).entity(errorResponse).build();
        }
    }

    @GET
    @Path("/navigation/sections/{sectionId}/access")
    @Produces(MediaType.APPLICATION_JSON)
    public Response checkSectionAccess(
            @PathParam("sectionId") String sectionId,
            @HeaderParam(ACTIVE_ROLE_HEADER) String activeRoleCode) {
        UserRole activeRole = parseActiveRole(activeRoleCode);
        boolean canAccess = navigationService.canAccessSection(sectionId, activeRole);
        ApiResponse<Boolean> response = ApiResponse.success(canAccess,
                canAccess ? "Access granted" : "Access denied");
        return Response.ok(response).build();
    }

    @GET
    @Path("/navigation/sections/all")
    @RolesAllowed("ADMIN")
    @Produces(MediaType.APPLICATION_JSON)
    public Response getAllSections() {
        var sections = navigationService.getAllSections();
        ApiResponse<List<NavigationService.NavigationItem>> response =
                ApiResponse.success(sections, "All navigation sections retrieved successfully");
        return Response.ok(response).build();
    }

    private UserRole parseActiveRole(String activeRoleCode) {
        if (activeRoleCode == null || activeRoleCode.isBlank()) {
            throw new BadRequestException("Missing required X-Active-Role header");
        }
        try {
            return UserRole.valueOf(activeRoleCode.trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            throw new BadRequestException("Invalid X-Active-Role header");
        }
    }
}
