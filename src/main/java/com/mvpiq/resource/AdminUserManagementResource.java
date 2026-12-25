package com.mvpiq.resource;

import com.mvpiq.enums.UserRole;
import com.mvpiq.model.AdminAuditLog;
import com.mvpiq.model.User;
import com.mvpiq.model.UserRoleAssignment;
import com.mvpiq.repositories.UserRepository;
import com.mvpiq.repositories.UserRoleRepository;
import com.mvpiq.security.RoleBasedSecurityService;
import com.mvpiq.service.AdminUserManagementService;
import io.quarkus.security.Authenticated;
import jakarta.inject.Inject;
import jakarta.ws.rs.*;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.transaction.Transactional;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

@Path("/api/admin")
@Authenticated
@Transactional
@Consumes(MediaType.APPLICATION_JSON)
@Produces(MediaType.APPLICATION_JSON)
public class AdminUserManagementResource {
    @Inject AdminUserManagementService service;
    @Inject RoleBasedSecurityService security;
    @Inject UserRepository users;
    @Inject UserRoleRepository assignments;

    public record StatusRequest(String status, String reason) {}
    public record RoleRequest(String roleCode, String reason) {}
    public record AdminUserDTO(UUID id, String username, String email, String displayName,
                               String status, OffsetDateTime createdAt, List<String> roles) {}
    public record AuditDTO(UUID id, UUID actorUserId, UUID targetUserId, String actionCode,
                           String roleCode, String previousValue, String newValue,
                           String reason, OffsetDateTime createdAt) {}

    @GET
    @Path("/users")
    public Response listUsers(@QueryParam("q") String query,
                              @QueryParam("status") @DefaultValue("ACTIVE") String status,
                              @QueryParam("role") String role,
                              @QueryParam("limit") @DefaultValue("100") int limit) {
        requireAdmin();
        if (!"ACTIVE".equals(status) && !"SUSPENDED".equals(status))
            throw new BadRequestException("status must be ACTIVE or SUSPENDED");
        String term = query == null ? "%" : "%" + query.trim().toLowerCase() + "%";
        String normalizedRole = role == null || role.isBlank() ? null : role.trim().toUpperCase();
        String jpql = "select distinct u from User u where u.deletedAt is null and u.status = ?1 "
                + "and (lower(u.username) like ?2 or lower(u.email) like ?2 or lower(u.displayName) like ?2)";
        if (normalizedRole != null) {
            jpql += " and exists (select assignment.id from UserRoleAssignment assignment "
                    + "join assignment.role assignedRole where assignment.user.id = u.id "
                    + "and upper(assignedRole.code) = ?3)";
        }
        jpql += " order by u.createdAt desc";
        var userQuery = normalizedRole == null
                ? users.find(jpql, status, term)
                : users.find(jpql, status, term, normalizedRole);
        List<AdminUserDTO> result = userQuery.page(0, Math.max(1, Math.min(limit, 100))).list().stream()
                .map(this::toDto)
                .toList();
        return Response.ok(result).build();
    }

    @PATCH
    @Path("/users/{userId}/status")
    public Response changeStatus(@PathParam("userId") UUID userId, StatusRequest request) {
        requireAdmin();
        if (request == null) throw new BadRequestException("Request body is required");
        User updated = service.changeStatus(currentUserId(), userId, request.status(), request.reason());
        return Response.ok(toDto(updated)).build();
    }

    @POST
    @Path("/users/{userId}/roles")
    public Response assignRole(@PathParam("userId") UUID userId, RoleRequest request) {
        requireAdmin();
        if (request == null) throw new BadRequestException("Request body is required");
        UserRoleAssignment assignment = service.assignRole(currentUserId(), userId, request.roleCode(), request.reason());
        return Response.status(Response.Status.CREATED).entity(toDto(assignment.getUser())).build();
    }

    @DELETE
    @Path("/users/{userId}/roles/{roleCode}")
    public Response revokeRole(@PathParam("userId") UUID userId, @PathParam("roleCode") String roleCode,
                               @QueryParam("reason") String reason) {
        requireAdmin();
        service.revokeRole(currentUserId(), userId, roleCode, reason);
        User updated = users.findById(userId);
        return Response.ok(toDto(updated)).build();
    }

    @GET
    @Path("/audit")
    public Response audit(@QueryParam("limit") @DefaultValue("100") int limit) {
        requireAdmin();
        List<AuditDTO> result = service.auditHistory(limit).stream().map(this::toAuditDto).toList();
        return Response.ok(result).build();
    }

    private AdminUserDTO toDto(User user) {
        List<String> roleCodes = assignments.findByUserId(user.getId()).stream()
                .map(UserRoleAssignment::getRole).map(r -> r.getCode()).sorted().toList();
        return new AdminUserDTO(user.getId(), user.getUsername(), user.getEmail(), user.getDisplayName(),
                user.getStatus(), user.getCreatedAt(), roleCodes);
    }

    private AuditDTO toAuditDto(AdminAuditLog log) {
        return new AuditDTO(log.getId(), log.getActor().getId(), log.getTarget().getId(),
                log.getActionCode(), log.getRoleCode(), log.getPreviousValue(), log.getNewValue(),
                log.getReason(), log.getCreatedAt());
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
