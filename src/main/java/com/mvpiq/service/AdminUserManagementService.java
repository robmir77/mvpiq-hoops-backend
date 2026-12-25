package com.mvpiq.service;

import com.mvpiq.enums.UserRole;
import com.mvpiq.model.*;
import com.mvpiq.repositories.*;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.persistence.LockModeType;
import jakarta.transaction.Transactional;
import jakarta.ws.rs.BadRequestException;
import jakarta.ws.rs.ClientErrorException;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.NotFoundException;

import java.util.List;
import java.util.UUID;

@ApplicationScoped
public class AdminUserManagementService {
    @Inject UserRepository users;
    @Inject RoleRepository roles;
    @Inject UserRoleRepository assignments;
    @Inject AdminAuditLogRepository audit;

    @Transactional
    public User changeStatus(UUID actorId, UUID targetId, String newStatus, String reason) {
        if (!"ACTIVE".equals(newStatus) && !"SUSPENDED".equals(newStatus))
            throw new BadRequestException("status must be ACTIVE or SUSPENDED");
        validateReason(reason);
        User actor = requireActiveAdmin(actorId);
        boolean targetIsAdmin = hasRole(targetId, UserRole.ADMIN);
        List<User> activeAdmins = "SUSPENDED".equals(newStatus) && targetIsAdmin
                ? lockActiveAdminUsers()
                : List.of();
        User target = users.findById(targetId, LockModeType.PESSIMISTIC_WRITE);
        if (target == null || target.getDeletedAt() != null) throw new NotFoundException("User not found");
        String previous = target.getStatus();
        if (newStatus.equals(previous)) throw new ClientErrorException("Account already has the requested status", Response.Status.CONFLICT);

        if ("SUSPENDED".equals(newStatus) && targetIsAdmin && activeAdmins.size() <= 1)
            throw new ClientErrorException("The last active administrator cannot be suspended", Response.Status.CONFLICT);

        target.setStatus(newStatus);
        audit.persist(AdminAuditLog.builder().actor(actor).target(target)
                .actionCode("USER_STATUS_CHANGED").previousValue(previous).newValue(newStatus)
                .reason(reason.trim()).build());
        return target;
    }

    @Transactional
    public UserRoleAssignment assignRole(UUID actorId, UUID targetId, String roleCode, String reason) {
        validateReason(reason);
        User actor = requireActiveAdmin(actorId);
        User target = users.findById(targetId, LockModeType.PESSIMISTIC_WRITE);
        if (target == null || target.getDeletedAt() != null) throw new NotFoundException("User not found");
        if (!"ACTIVE".equals(target.getStatus())) throw new ClientErrorException("Roles can only be assigned to active accounts", Response.Status.CONFLICT);
        UserRole role = parseAssignableRole(roleCode);
        Role roleEntity = roles.findByCode(role.name()).orElseThrow(() -> new NotFoundException("Role not found"));
        if (assignments.existsByUserIdAndRoleId(targetId, roleEntity.getId()))
            throw new ClientErrorException("Role is already assigned", Response.Status.CONFLICT);
        UserRoleAssignment assignment = UserRoleAssignment.builder().user(target).role(roleEntity).build();
        assignments.persist(assignment);
        audit.persist(AdminAuditLog.builder().actor(actor).target(target).actionCode("ROLE_ASSIGNED")
                .roleCode(role.name()).newValue("ASSIGNED").reason(reason.trim()).build());
        return assignment;
    }

    @Transactional
    public void revokeRole(UUID actorId, UUID targetId, String roleCode, String reason) {
        validateReason(reason);
        User actor = requireActiveAdmin(actorId);
        User target = users.findById(targetId, LockModeType.PESSIMISTIC_WRITE);
        if (target == null || target.getDeletedAt() != null) throw new NotFoundException("User not found");
        UserRole role = parseAssignableRole(roleCode);
        Role roleEntity = roles.findByCode(role.name()).orElseThrow(() -> new NotFoundException("Role not found"));
        UserRoleAssignment assignment = assignments.findByUserIdAndRoleId(targetId, roleEntity.getId());
        if (assignment == null) throw new NotFoundException("Role assignment not found");
        if (assignments.findByUserId(targetId).size() <= 1)
            throw new ClientErrorException("An account must retain at least one role", Response.Status.CONFLICT);
        assignments.delete(assignment);
        audit.persist(AdminAuditLog.builder().actor(actor).target(target).actionCode("ROLE_REVOKED")
                .roleCode(role.name()).previousValue("ASSIGNED").newValue("REVOKED")
                .reason(reason.trim()).build());
    }

    @Transactional
    public List<AdminAuditLog> auditHistory(int limit) {
        return audit.latest(limit);
    }

    private User requireActiveAdmin(UUID actorId) {
        User actor = users.findById(actorId);
        if (actor == null || actor.getDeletedAt() != null || !"ACTIVE".equals(actor.getStatus())
                || !hasRole(actorId, UserRole.ADMIN))
            throw new jakarta.ws.rs.ForbiddenException("An active administrator account is required");
        return actor;
    }

    private boolean hasRole(UUID userId, UserRole role) {
        return assignments.findByUserId(userId).stream()
                .map(UserRoleAssignment::getRole)
                .anyMatch(value -> role.name().equals(value.getCode()));
    }

    private List<User> lockActiveAdminUsers() {
        return users.find("select distinct u from User u join u.userRoles assignment join assignment.role role "
                        + "where role.code = ?1 and u.status = ?2 and u.deletedAt is null order by u.id",
                "ADMIN", "ACTIVE").withLock(LockModeType.PESSIMISTIC_WRITE).list();
    }

    private UserRole parseAssignableRole(String code) {
        if (code == null || code.isBlank()) throw new BadRequestException("roleCode is required");
        final UserRole role;
        try { role = UserRole.valueOf(code.trim().toUpperCase()); }
        catch (IllegalArgumentException ex) { throw new BadRequestException("Unsupported roleCode"); }
        if (role == UserRole.ADMIN || role == UserRole.PLAYER)
            throw new BadRequestException("ADMIN and PLAYER roles cannot be changed through this endpoint");
        return role;
    }

    private void validateReason(String reason) {
        if (reason == null || reason.trim().length() < 5 || reason.trim().length() > 500)
            throw new BadRequestException("A reason between 5 and 500 characters is required");
    }
}
