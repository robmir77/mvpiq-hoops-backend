package com.mvpiq.resource;

import com.mvpiq.security.RoleBasedSecurityService;
import com.mvpiq.service.AccountErasureService;
import io.quarkus.security.Authenticated;
import jakarta.enterprise.context.RequestScoped;
import jakarta.inject.Inject;
import jakarta.ws.rs.NotAuthorizedException;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import java.util.UUID;

@Path("/api/account/erasure")
@RequestScoped
@Authenticated
@Produces(MediaType.APPLICATION_JSON)
public class AccountErasureResource {
    @Inject RoleBasedSecurityService security;
    @Inject AccountErasureService erasure;

    public record ErasureRequestResponse(UUID requestId, String status, String message) {}

    @POST
    public Response requestErasure() {
        UUID userId = security.getCurrentUserId();
        if (userId == null) throw new NotAuthorizedException("Authenticated account is required");
        UUID requestId = erasure.requestOwnAccountErasure(userId);
        String status = erasure.getRequestStatus(requestId);
        String message = "COMPLETED".equals(status)
                ? "The account erasure request has already been completed."
                : "Account access has been suspended; erasure processing is queued or awaiting review.";
        return Response.accepted(new ErasureRequestResponse(
                requestId, status, message))
                .build();
    }
}
