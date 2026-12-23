package com.mvpiq.security;

import com.mvpiq.enums.UserRole;
import com.mvpiq.model.UserRoleAssignment;
import com.mvpiq.repositories.UserRoleRepository;
import io.quarkus.security.identity.SecurityIdentity;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import lombok.extern.slf4j.Slf4j;
import org.eclipse.microprofile.jwt.JsonWebToken;

import java.util.*;

@ApplicationScoped
@Slf4j
public class RoleBasedSecurityService {

    @Inject
    SecurityIdentity securityIdentity;

    @Inject
    UserRoleRepository userRoleRepository;

    public boolean hasRole(UserRole role) {
        return securityIdentity.hasRole(role.name());
    }

    private void debugJwtToken() {
        try {
            if (securityIdentity.getPrincipal() instanceof JsonWebToken jwt) {
                log.info("=== JWT TOKEN DEBUG ===");
                log.info("Subject: {}", jwt.getSubject());
                log.info("Issuer: {}", jwt.getIssuer());
                log.info("All Claims: {}", jwt.getClaimNames());
                log.info("Available Roles: {}", securityIdentity.getRoles());
                log.info("Principal Name: {}", jwt.getName());
                log.info("==================");
            } else {
                log.warn("Principal is not JsonWebToken: {}", securityIdentity.getPrincipal().getClass().getName());
            }
        } catch (Exception e) {
            log.error("Error debugging JWT token: {}", e.getMessage(), e);
        }
    }

    public boolean hasAnyRole(UserRole... roles) {
        return Arrays.stream(roles).anyMatch(role -> securityIdentity.hasRole(role.name()));
    }

    public boolean hasAllRoles(UserRole... roles) {
        return Arrays.stream(roles).allMatch(role -> securityIdentity.hasRole(role.name()));
    }

    public boolean isOwner(UUID resourceOwnerId) {
        if (resourceOwnerId == null) return false;
        String currentUserId = securityIdentity.getAttribute("user_id");
        if (currentUserId == null) return false;
        try {
            return UUID.fromString(currentUserId).equals(resourceOwnerId);
        } catch (IllegalArgumentException e) {
            log.error("Invalid UUID format for current user ID: {}", currentUserId);
            return false;
        }
    }

    public UUID getCurrentUserId() {
        String userIdStr = securityIdentity.getAttribute("user_id");
        if (userIdStr == null) return null;
        try {
            return UUID.fromString(userIdStr);
        } catch (IllegalArgumentException e) {
            log.error("Invalid UUID format for current user ID: {}", userIdStr);
            return null;
        }
    }

    /** Checks an active UI role against current database assignments, not JWT claims. */
    public boolean hasAssignedRole(UserRole role) {
        UUID userId = getCurrentUserId();
        if (userId == null || role == null) return false;
        return userRoleRepository.findByUserId(userId).stream()
                .map(UserRoleAssignment::getRole)
                .anyMatch(assigned -> role.name().equals(assigned.getCode()));
    }

    public String getCurrentUsername() {
        return securityIdentity.getAttribute("username");
    }

    public String getCurrentEmail() {
        return securityIdentity.getAttribute("email");
    }

    public boolean canAccessResource(UUID resourceOwnerId, UserRole... allowedRoles) {
        if (hasRole(UserRole.ADMIN)) return true;
        if (isOwner(resourceOwnerId)) return true;
        return hasAnyRole(allowedRoles);
    }

    public boolean canScout() {
        return hasRole(UserRole.SCOUT) || hasRole(UserRole.ADMIN) || hasRole(UserRole.TRAINER);
    }

    public boolean canTrain() {
        return hasRole(UserRole.TRAINER) || hasRole(UserRole.ADMIN);
    }

    public boolean canCreateContent() {
        return hasRole(UserRole.CREATOR) || hasRole(UserRole.ADMIN);
    }

    public boolean canManageUsers() {
        return hasRole(UserRole.ADMIN);
    }

    public Set<String> getCurrentRoles() {
        return securityIdentity.getRoles();
    }

    public boolean isAnonymous() {
        return securityIdentity.isAnonymous();
    }

    public UserSecurityInfo getCurrentUserSecurityInfo() {
        UUID userId = getCurrentUserId();
        Set<String> roleCodes = new HashSet<>();
        if (userId != null) {
            List<UserRoleAssignment> userRoles = userRoleRepository.findByUserId(userId);
            roleCodes = userRoles.stream()
                    .map(ur -> ur.getRole().getCode())
                    .collect(java.util.stream.Collectors.toSet());
        }
        return UserSecurityInfo.builder()
                .userId(userId)
                .username(getCurrentUsername())
                .email(getCurrentEmail())
                .roles(getCurrentRoles())
                .roleCodes(roleCodes)
                .build();
    }

    @lombok.Builder
    @lombok.Data
    public static class UserSecurityInfo {
        private UUID userId;
        private String username;
        private String email;
        private Set<String> roles;
        private Set<String> roleCodes;
    }
}
