package com.mvpiq.security;

import com.mvpiq.enums.UserRole;
import com.mvpiq.model.UserRoleAssignment;
import com.mvpiq.repositories.UserRoleRepository;
import io.quarkus.security.identity.AuthenticationRequestContext;
import io.quarkus.security.identity.SecurityIdentity;
import io.quarkus.security.runtime.QuarkusPrincipal;
import io.quarkus.security.runtime.QuarkusSecurityIdentity;
import io.smallrye.mutiny.Uni;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.eclipse.microprofile.jwt.Claims;
import org.eclipse.microprofile.jwt.JsonWebToken;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@ApplicationScoped
public class SecurityIdentityRoleMapper {

    @Inject
    UserRoleRepository userRoleRepository;

    public Uni<SecurityIdentity> map(SecurityIdentity identity, AuthenticationRequestContext context) {
        if (identity.isAnonymous()) {
            return Uni.createFrom().item(identity);
        }

        JsonWebToken jwt = (JsonWebToken) identity.getPrincipal();
        Set<String> roles = new HashSet<>();

        String userIdStr = jwt.getClaim(Claims.sub);
        UUID userId = UUID.fromString(userIdStr);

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

        QuarkusSecurityIdentity.Builder builder = QuarkusSecurityIdentity.builder()
                .setPrincipal(new QuarkusPrincipal(jwt.getName()))
                .addRoles(roles)
                .addAttribute("user_id", userIdStr)
                .addAttribute("username", jwt.getClaim("preferred_username"))
                .addAttribute("email", jwt.getClaim("email"));

        return Uni.createFrom().item(builder.build());
    }
}
