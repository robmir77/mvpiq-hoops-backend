package com.mvpiq.resource;

import com.mvpiq.dto.ApiResponse;
import com.mvpiq.dto.ConsentRecordDTO;
import com.mvpiq.dto.GuardianRelationshipDTO;
import com.mvpiq.enums.UserRole;
import com.mvpiq.security.RoleBasedSecurityService;
import com.mvpiq.service.GuardianConsentService;
import com.mvpiq.service.TrainingService;
import io.quarkus.security.Authenticated;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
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
    @Inject TrainingService trainingService;

    public record GuardianRequest(UUID guardianId, String relationshipType) {}
    public record GuardianVerificationRequest(String verificationReference) {}
    public record GuardianRejectionRequest(String rejectionReason) {}
    public record ConsentRequest(String consentType, UUID trainerId, String policyVersion, String status,
                                 UUID guardianRelationshipId, String evidenceReference) {}

    @Transactional
    @POST
    @Path("/athletes/{athleteId}/guardians")
    public Response requestGuardian(@PathParam("athleteId") UUID athleteId, GuardianRequest request) {
        UUID actorId = currentUserId();
        if (request == null) throw new BadRequestException("Request body is required");
        var result = service.requestRelationship(athleteId, actorId, request.guardianId(), request.relationshipType());
        return Response.status(Response.Status.CREATED)
                .entity(ApiResponse.success(GuardianRelationshipDTO.from(result), "Guardian relationship requested")).build();
    }

    @Transactional
    @GET
    @Path("/guardians/mine")
    public Response myGuardianRelationships() {
        var result = service.relationshipsForGuardian(currentUserId()).stream().map(GuardianRelationshipDTO::from).toList();
        return Response.ok(ApiResponse.success(result, "Guardian relationships retrieved")).build();
    }

    @Transactional
    @GET
    @Path("/guardians/pending")
    public Response pendingGuardianRelationships() {
        requireAdmin();
        var result = service.pendingRelationships().stream().map(GuardianRelationshipDTO::from).toList();
        return Response.ok(ApiResponse.success(result, "Pending guardian relationships retrieved")).build();
    }

    @Transactional
    @GET
    @Path("/athletes/{athleteId}/guardians")
    public Response athleteGuardianRelationships(@PathParam("athleteId") UUID athleteId) {
        var result = service.relationshipsForAthlete(athleteId, currentUserId(), security.hasRole(UserRole.ADMIN))
                .stream().map(GuardianRelationshipDTO::from).toList();
        return Response.ok(ApiResponse.success(result, "Athlete guardian relationships retrieved")).build();
    }

    @Transactional
    @GET
    @Path("/athletes/{athleteId}/program-interest")
    public Response athleteProgramInterestRequests(@PathParam("athleteId") UUID athleteId) {
        UUID actorId = currentUserId();
        if (!security.hasRole(UserRole.ADMIN) && !athleteId.equals(actorId)) {
            service.requireVerifiedGuardian(athleteId, actorId);
        }
        var result = trainingService.getMyProgramInterestRequests(athleteId);
        return Response.ok(ApiResponse.success(result, "Athlete program interest requests retrieved")).build();
    }

    @Transactional
    @POST
    @Path("/guardians/{relationshipId}/accept")
    public Response acceptGuardian(@PathParam("relationshipId") UUID relationshipId) {
        var result = service.acceptRelationship(relationshipId, currentUserId());
        return Response.ok(ApiResponse.success(GuardianRelationshipDTO.from(result), "Guardian relationship accepted")).build();
    }

    @Transactional
    @POST
    @Path("/guardians/{relationshipId}/verify")
    public Response verifyGuardian(@PathParam("relationshipId") UUID relationshipId,
                                   GuardianVerificationRequest request) {
        requireAdmin();
        if (request == null) throw new BadRequestException("Verification reference is required");
        var result = service.verifyRelationship(relationshipId, currentUserId(), request.verificationReference());
        return Response.ok(ApiResponse.success(GuardianRelationshipDTO.from(result), "Guardian relationship verified")).build();
    }

    @Transactional
    @POST
    @Path("/guardians/{relationshipId}/reject")
    public Response rejectGuardian(@PathParam("relationshipId") UUID relationshipId,
                                   GuardianRejectionRequest request) {
        requireAdmin();
        if (request == null) throw new BadRequestException("A rejection reason is required");
        var result = service.rejectRelationship(relationshipId, currentUserId(), request.rejectionReason());
        return Response.ok(ApiResponse.success(GuardianRelationshipDTO.from(result), "Guardian relationship rejected")).build();
    }

    @Transactional
    @DELETE
    @Path("/guardians/{relationshipId}")
    public Response revokeGuardian(@PathParam("relationshipId") UUID relationshipId) {
        boolean admin = security.hasRole(UserRole.ADMIN);
        var result = service.revokeRelationship(relationshipId, currentUserId(), admin);
        return Response.ok(ApiResponse.success(GuardianRelationshipDTO.from(result), "Guardian relationship revoked")).build();
    }

    @Transactional
    @POST
    @Path("/athletes/{athleteId}/consents")
    public Response appendConsent(@PathParam("athleteId") UUID athleteId, ConsentRequest request) {
        if (request == null) throw new BadRequestException("Request body is required");
        var result = service.appendConsent(athleteId, currentUserId(), request.consentType(), request.trainerId(),
                request.policyVersion(), request.status(), request.guardianRelationshipId(), request.evidenceReference());
        return Response.status(Response.Status.CREATED)
                .entity(ApiResponse.success(ConsentRecordDTO.from(result), "Consent event recorded")).build();
    }

    @Transactional
    @GET
    @Path("/athletes/{athleteId}/consents")
    public Response consentHistory(@PathParam("athleteId") UUID athleteId,
                                   @QueryParam("consentType") String consentType,
                                   @QueryParam("trainerId") UUID trainerId) {
        List<ConsentRecordDTO> history = service.history(athleteId, currentUserId(),
                security.hasRole(UserRole.ADMIN), consentType, trainerId).stream().map(ConsentRecordDTO::from).toList();
        return Response.ok(ApiResponse.success(history, "Consent history retrieved")).build();
    }

    @Transactional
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