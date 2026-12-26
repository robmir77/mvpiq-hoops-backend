package com.mvpiq.resource;

import com.mvpiq.enums.UserRole;
import com.mvpiq.security.RoleBasedSecurityService;
import com.mvpiq.service.AccountErasureService;
import io.quarkus.security.Authenticated;
import jakarta.enterprise.context.RequestScoped;
import jakarta.inject.Inject;
import jakarta.ws.rs.*;
import java.util.List;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import java.util.UUID;

@Path("/api/admin/erasure")
@RequestScoped
@Authenticated
@Consumes(MediaType.APPLICATION_JSON)
@Produces(MediaType.APPLICATION_JSON)
public class AdminAccountErasureResource {
    @Inject RoleBasedSecurityService security;
    @Inject AccountErasureService erasure;

    public record ReviewRequest(String reviewCode) {}

    @GET
    @Path("/review-required")
    public List<AccountErasureService.ErasureReviewItem> listReviewRequired() {
        if (!security.hasAssignedRole(UserRole.ADMIN)) {
            throw new ForbiddenException("An active administrator is required.");
        }
        return erasure.listReviewRequired();
    }

    @POST
    @Path("/{requestId}/retry")
    public Response retryErasure(@PathParam("requestId") UUID requestId) {
        if (!security.hasAssignedRole(UserRole.ADMIN)) {
            throw new ForbiddenException("An active administrator is required.");
        }
        erasure.retryErasureWorker(requestId, security.getCurrentUserId());
        return Response.accepted().build();
    }

    @POST
    @Path("/{requestId}/retry-storage")
    public Response retryStorage(@PathParam("requestId") UUID requestId) {
        if (!security.hasAssignedRole(UserRole.ADMIN)) {
            throw new ForbiddenException("An active administrator is required.");
        }
        erasure.retryDeadLetterStorage(requestId, security.getCurrentUserId());
        return Response.accepted().build();
    }

    @POST
    @Path("/{requestId}/review")
    public Response completeReview(@PathParam("requestId") UUID requestId, ReviewRequest request) {
        if (!security.hasAssignedRole(UserRole.ADMIN)) {
            throw new ForbiddenException("An active administrator is required.");
        }
        if (request == null) throw new BadRequestException("Review code is required.");
        UUID adminId = security.getCurrentUserId();
        erasure.completeManualReview(requestId, adminId, request.reviewCode());
        return Response.noContent().build();
    }
}
