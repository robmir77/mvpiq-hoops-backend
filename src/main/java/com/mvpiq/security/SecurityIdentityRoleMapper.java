package com.mvpiq.security;

import io.quarkus.security.identity.AuthenticationRequestContext;
import io.quarkus.security.identity.SecurityIdentity;
import io.quarkus.security.identity.SecurityIdentityAugmentor;
import io.smallrye.mutiny.Uni;
import jakarta.annotation.Priority;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

@ApplicationScoped
@Priority(1)
public class SecurityIdentityRoleMapper implements SecurityIdentityAugmentor {

    @Inject
    UserRoleIdentityAugmentor userRoleIdentityAugmentor;

    @Override
    public Uni<SecurityIdentity> augment(SecurityIdentity identity, AuthenticationRequestContext context) {
        if (identity.isAnonymous()) {
            return Uni.createFrom().item(identity);
        }

        // Panache/Hibernate is blocking and needs an active CDI request context.
        return context.runBlocking(() -> userRoleIdentityAugmentor.augment(identity));
    }
}
