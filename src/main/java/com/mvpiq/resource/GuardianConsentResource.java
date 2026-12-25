package com.mvpiq.resource;

import com.mvpiq.dto.ApiResponse;
import com.mvpiq.dto.ConsentRecordDTO;
import com.mvpiq.dto.GuardianRelationshipDTO;
import com.mvpiq.enums.UserRole;
import com.mvpiq.security.RoleBasedSecurityService;
import com.mvpiq.service.GuardianConsentService;
import io.quarkus.security.Authenticated;
import jakarta.inject.Inject;
import jakarta.ws.rs.*;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import java.util.List;
import java.util.UUID;

@Path("/api")
@Authenticated
@Consumes(MediaType.APPLICATION_JSON)
@Produces(MediaType.APPLICATION_JSON)
public class GuardianConsentResource {
    @Inject GuardianConsentService service;
    @Inject RoleBasedSecurityService security;

    public record GuardianRequest(UUID guardianId, String relationshipType) {}
    public record ConsentRequest(String consentType, UUID trainerId, String policyVersion, String status,
                                 UUID guardianRelationshipId, String evidenceReference) {}

    @POST
    @Path("/athletes/{athleteId}/guardians")
    public Response requestGuardian(@PathParam("athleteId") UUID athleteId, GuardianRequest request) {
        UUID actorId = currentUserId();
        if (request == null) throw new BadRequestException("Request body is required");
        var result = service.requestRelationship(athleteId, actorId, request.guardianId(), request.relationshipType());
        return Response.status(Response.Status.CREATED)
                .entity(ApiResponse.success(GuardianRelationshipDTO.from(result), "Guardian relationship requested")).build();
    }

    @POST
    @Path("/guardians/{relationshipId}/verify")
    public Response verifyGuardian(@PathParam("relationshipId") UUID relationshipId) {
        requireAdmin();
        var result = service.verifyRelationship(relationshipId, currentUserId());
        return Response.ok(ApiResponse.success(GuardianRelationshipDTO.from(result), "Guardian relationship verified")).build();
    }

    @DELETE
    @Path("/guardians/{relationshipId}")
    public Response revokeGuardian(@PathParam("relationshipId") UUID relationshipId) {
        boolean admin = security.hasRole(UserRole.ADMIN);
        var result = service.revokeRelationship(relationshipId, currentUserId(), admin);
        return Response.ok(ApiResponse.success(GuardianRelationshipDTO.from(result), "Guardian relationship revoked")).build();
    }

    @POST
    @Path("/athletes/{athleteId}/consents")
    public Response appendConsent(@PathParam("athleteId") UUID athleteId, ConsentRequest request) {
        if (request == null) throw new BadRequestException("Request body is required");
        var result = service.appendConsent(athleteId, currentUserId(), request.consentType(), request.trainerId(),
                request.policyVersion(), request.status(), request.guardianRelationshipId(), request.evidenceReference());
        return Response.status(Response.Status.CREATED)
                .entity(ApiResponse.success(ConsentRecordDTO.from(result), "Consent event recorded")).build();
    }

    @GET
    @Path("/athletes/{athleteId}/consents")
    public Response consentHistory(@PathParam("athleteId") UUID athleteId,
                                   @QueryParam("consentType") String consentType,
                                   @QueryParam("trainerId") UUID trainerId) {
        List<ConsentRecordDTO> history = service.history(athleteId, currentUserId(),
                security.hasRole(UserRole.ADMIN), consentType, trainerId).stream().map(ConsentRecordDTO::from).toList();
        return Response.ok(ApiResponse.success(history, "Consent history retrieved")).build();
    }

    @GET
    @Path("/athletes/{athleteId}/consents/current")
    public Response currentConsent(@PathParam("athleteId") UUID athleteId,
                                   @QueryParam("consentType") String consentType,
                                   @QueryParam("trainerId") UUID trainerId) {
        var current = service.current(athleteId, currentUserId(), security.hasRole(UserRole.ADMIN), consentType, trainerId);
        return Response.ok(ApiResponse.success(current == null ? null : ConsentRecordDTO.from(current),
                "Current consent retrieved")).build();
    }

    private UUID currentUserId() {
        UUID id = security.getCurrentUserId();
        if (id == null) throw new NotAuthorizedException("Authenticated user identity is missing");
        return id;
    }

    private void requireAdmin() {
        if (!security.hasRole(UserRole.ADMIN)) throw new ForbiddenException("Administrator role required");
    }
}