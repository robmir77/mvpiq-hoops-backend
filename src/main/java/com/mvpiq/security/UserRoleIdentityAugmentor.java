package com.mvpiq.security;

import com.mvpiq.enums.UserRole;
import com.mvpiq.model.UserRoleAssignment;
import com.mvpiq.repositories.UserRoleRepository;
import com.mvpiq.repositories.UserRepository;
import com.mvpiq.repositories.RevokedAccessTokenRepository;
import io.quarkus.security.AuthenticationFailedException;
import io.quarkus.security.identity.SecurityIdentity;
import io.quarkus.security.runtime.QuarkusSecurityIdentity;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.context.control.ActivateRequestContext;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import org.eclipse.microprofile.jwt.Claims;
import org.eclipse.microprofile.jwt.JsonWebToken;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Performs the blocking, request-context-dependent lookup of authoritative roles.
 */
@ApplicationScoped
public class UserRoleIdentityAugmentor {

    @Inject
    UserRoleRepository userRoleRepository;

    @Inject
    RevokedAccessTokenRepository revokedTokenRepository;

    @Inject
    UserRepository userRepository;

    @ActivateRequestContext
    @Transactional
    public SecurityIdentity augment(SecurityIdentity identity) {
        if (!(identity.getPrincipal() instanceof JsonWebToken jwt)) {
            return identity;
        }

        String tokenId = jwt.getTokenID();
        if (tokenId != null && revokedTokenRepository.existsByJti(tokenId)) {
            throw new AuthenticationFailedException("Access token has been revoked");
        }

        QuarkusSecurityIdentity.Builder builder = QuarkusSecurityIdentity.builder()
                .setPrincipal(identity.getPrincipal())
                .addAttributes(identity.getAttributes())
                .addCredentials(identity.getCredentials());

        String userIdStr = jwt.getClaim(Claims.sub);
        if (userIdStr == null || userIdStr.isBlank()) {
            return builder.build();
        }

        final UUID userId;
        try {
            userId = UUID.fromString(userIdStr);
        } catch (IllegalArgumentException ex) {
            return builder.build();
        }

        // Account lifecycle is authoritative too: a still-valid JWT must not
        // preserve access after suspension, deactivation, or soft deletion.
        com.mvpiq.model.User account = userRepository.findById(userId);
        if (account == null || account.getDeletedAt() != null || !"ACTIVE".equals(account.getStatus())) {
            throw new AuthenticationFailedException("Account is not active");
        }

        // Database assignments are authoritative: do not copy JWT-derived roles.
        Set<String> roles = new HashSet<>();
        List<UserRoleAssignment> assignments = userRoleRepository.findByUserId(userId);
        for (UserRoleAssignment assignment : assignments) {
            String roleCode = assignment.getRole().getCode();
            try {
                roles.add(UserRole.valueOf(roleCode).name());
            } catch (IllegalArgumentException ignored) {
                // Unknown or retired role codes grant no authority.
            }
        }

        builder.addRoles(roles)
                .addAttribute("user_id", userIdStr)
                .addAttribute("username", jwt.getClaim("preferred_username"))
                .addAttribute("email", jwt.getClaim("email"));

        return builder.build();
    }
}
