package com.mvpiq.resource;

import com.mvpiq.enums.UserRole;
import com.mvpiq.security.RoleBasedSecurityService;
import com.mvpiq.service.StorageReconciliationService;
import io.quarkus.security.Authenticated;
import jakarta.enterprise.context.RequestScoped;
import jakarta.inject.Inject;
import jakarta.ws.rs.DefaultValue;
import jakarta.ws.rs.ForbiddenException;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;

import java.util.List;

@Path("/api/admin/storage-reconciliation")
@RequestScoped
@Authenticated
@Produces(MediaType.APPLICATION_JSON)
public class AdminStorageReconciliationResource {
    @Inject RoleBasedSecurityService security;
    @Inject StorageReconciliationService reconciliation;

    @GET
    @Path("/findings")
    public List<StorageReconciliationService.FindingItem> listOpenFindings(
            @QueryParam("limit") @DefaultValue("100") int limit) {
        if (!security.hasAssignedRole(UserRole.ADMIN)) {
            throw new ForbiddenException("An active administrator is required.");
        }
        return reconciliation.listOpenFindings(limit);
    }
}
