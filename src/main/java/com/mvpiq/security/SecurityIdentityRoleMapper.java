package com.mvpiq.security;

import com.mvpiq.enums.UserRole;
import com.mvpiq.model.UserRoleAssignment;
import com.mvpiq.repositories.UserRoleRepository;
import io.quarkus.security.identity.AuthenticationRequestContext;
import io.quarkus.security.identity.SecurityIdentity;
import io.quarkus.security.identity.SecurityIdentityAugmentor;
import io.quarkus.security.runtime.QuarkusSecurityIdentity;
import io.smallrye.mutiny.Uni;
import jakarta.annotation.Priority;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.eclipse.microprofile.jwt.Claims;
import org.eclipse.microprofile.jwt.JsonWebToken;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@ApplicationScoped
@Priority(1)
public class SecurityIdentityRoleMapper implements SecurityIdentityAugmentor {

    @Inject
    UserRoleRepository userRoleRepository;

    @Override
    public Uni<SecurityIdentity> augment(SecurityIdentity identity, AuthenticationRequestContext context) {
        if (identity.isAnonymous()) {
            return Uni.createFrom().item(identity);
        }

        if (!(identity.getPrincipal() instanceof JsonWebToken jwt)) {
            return Uni.createFrom().item(identity);
        }

        Set<String> roles = new HashSet<>();
        String userIdStr = jwt.getClaim(Claims.sub);
        if (userIdStr == null || userIdStr.isBlank()) {
            return Uni.createFrom().item(identity);
        }

        final UUID userId;
        try {
            userId = UUID.fromString(userIdStr);
        } catch (IllegalArgumentException ex) {
            return Uni.createFrom().item(identity);
        }

        // The RBAC database is authoritative. Never restore a removed role
        // from a stale JWT claim and never invent PLAYER when assignments are absent.
        List<UserRoleAssignment> userRoles = userRoleRepository.findByUserId(userId);
        for (UserRoleAssignment assignment : userRoles) {
            String roleCode = assignment.getRole().getCode();
            try {
                roles.add(UserRole.valueOf(roleCode).name());
            } catch (IllegalArgumentException ignored) {
                // Unknown or retired role codes grant no authority.
            }
        }

        // Build a fresh identity so roles from stale JWT claims cannot survive.
        // Keep the JWT principal itself so downstream code can still read its claims.
        QuarkusSecurityIdentity.Builder builder = QuarkusSecurityIdentity.builder()
                .setPrincipal(jwt)
                .addRoles(roles)
                .addAttribute("user_id", userIdStr)
                .addAttribute("username", jwt.getClaim("preferred_username"))
                .addAttribute("email", jwt.getClaim("email"));

        return Uni.createFrom().item(builder.build());
    }
}
