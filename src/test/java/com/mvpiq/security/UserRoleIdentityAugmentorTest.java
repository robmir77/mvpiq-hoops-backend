package com.mvpiq.security;

import com.mvpiq.repositories.RevokedAccessTokenRepository;
import com.mvpiq.repositories.UserRoleRepository;
import io.quarkus.security.AuthenticationFailedException;
import io.quarkus.security.identity.SecurityIdentity;
import org.eclipse.microprofile.jwt.JsonWebToken;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

class UserRoleIdentityAugmentorTest {
    @Test
    void rejectsPreviouslyRevokedJwtBeforeBuildingIdentity() {
        JsonWebToken jwt = mock(JsonWebToken.class);
        when(jwt.getTokenID()).thenReturn("revoked-token-id");
        SecurityIdentity identity = mock(SecurityIdentity.class);
        when(identity.getPrincipal()).thenReturn(jwt);
        RevokedAccessTokenRepository revoked = mock(RevokedAccessTokenRepository.class);
        when(revoked.existsByJti("revoked-token-id")).thenReturn(true);

        UserRoleIdentityAugmentor augmentor = new UserRoleIdentityAugmentor();
        augmentor.revokedTokenRepository = revoked;
        augmentor.userRoleRepository = mock(UserRoleRepository.class);

        assertThrows(AuthenticationFailedException.class, () -> augmentor.augment(identity));
        verifyNoInteractions(augmentor.userRoleRepository);
    }
}