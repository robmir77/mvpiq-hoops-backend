package com.mvpiq.security;

import com.mvpiq.model.Role;
import com.mvpiq.model.User;
import com.mvpiq.model.UserRoleAssignment;
import com.mvpiq.repositories.UserRoleRepository;
import com.mvpiq.repositories.UserRepository;
import com.mvpiq.repositories.RevokedAccessTokenRepository;
import io.quarkus.security.AuthenticationFailedException;
import io.quarkus.security.runtime.QuarkusSecurityIdentity;
import org.eclipse.microprofile.jwt.Claims;
import org.eclipse.microprofile.jwt.JsonWebToken;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class UserRoleIdentityAugmentorTest {

    @Test
    void replacesTokenRolesWithDatabaseAssignmentsAndPreservesIdentityData() {
        UUID userId = UUID.randomUUID();
        JsonWebToken jwt = mock(JsonWebToken.class);
        when(jwt.getClaim(Claims.sub)).thenReturn(userId.toString());
        when(jwt.getClaim("preferred_username")).thenReturn("player-one");
        when(jwt.getClaim("email")).thenReturn("player@example.invalid");

        var original = QuarkusSecurityIdentity.builder()
                .setPrincipal(jwt)
                .addRole("ADMIN")
                .addAttribute("existing", "preserved")
                .build();

        UserRoleRepository repository = mock(UserRoleRepository.class);
        UserRepository users = mock(UserRepository.class);
        User account = new User();
        account.setId(userId);
        account.setStatus("ACTIVE");
        when(users.findById(userId)).thenReturn(account);
        when(repository.findByUserId(userId)).thenReturn(List.of(
                UserRoleAssignment.builder().role(Role.builder().code("PLAYER").build()).build()
        ));

        UserRoleIdentityAugmentor augmentor = new UserRoleIdentityAugmentor();
        augmentor.userRoleRepository = repository;
        augmentor.userRepository = users;
        augmentor.revokedTokenRepository = mock(RevokedAccessTokenRepository.class);

        var result = augmentor.augment(original);

        assertEquals(jwt, result.getPrincipal());
        assertEquals(java.util.Set.of("PLAYER"), result.getRoles());
        assertEquals(userId.toString(), result.getAttribute("user_id"));
        assertEquals("player-one", result.getAttribute("username"));
        assertEquals("player@example.invalid", result.getAttribute("email"));
        assertEquals("preserved", result.getAttribute("existing"));
        verify(repository).findByUserId(userId);
    }

    @Test
    void rejectsInactiveAccountEvenWhenJwtHasValidRoles() {
        UUID userId = UUID.randomUUID();
        JsonWebToken jwt = mock(JsonWebToken.class);
        when(jwt.getClaim(Claims.sub)).thenReturn(userId.toString());
        var identity = QuarkusSecurityIdentity.builder().setPrincipal(jwt).addRole("ADMIN").build();

        User account = new User();
        account.setId(userId);
        account.setStatus("SUSPENDED");
        UserRepository users = mock(UserRepository.class);
        when(users.findById(userId)).thenReturn(account);

        UserRoleIdentityAugmentor augmentor = new UserRoleIdentityAugmentor();
        augmentor.userRepository = users;
        augmentor.userRoleRepository = mock(UserRoleRepository.class);
        augmentor.revokedTokenRepository = mock(RevokedAccessTokenRepository.class);

        assertThrows(AuthenticationFailedException.class, () -> augmentor.augment(identity));
        verifyNoInteractions(augmentor.userRoleRepository);
    }

    @Test
    void invalidJwtSubjectDoesNotRetainTokenRolesOrQueryDatabase() {
        JsonWebToken jwt = mock(JsonWebToken.class);
        when(jwt.getClaim(Claims.sub)).thenReturn("not-a-uuid");

        var original = QuarkusSecurityIdentity.builder()
                .setPrincipal(jwt)
                .addRole("ADMIN")
                .build();

        UserRoleRepository repository = mock(UserRoleRepository.class);
        UserRoleIdentityAugmentor augmentor = new UserRoleIdentityAugmentor();
        augmentor.userRoleRepository = repository;

        var result = augmentor.augment(original);

        assertTrue(result.getRoles().isEmpty());
        assertNull(result.getAttribute("user_id"));
        verifyNoInteractions(repository);
    }
    @Test
    void rejectsPreviouslyRevokedJwtBeforeBuildingIdentity() {
        JsonWebToken jwt = mock(JsonWebToken.class);
        when(jwt.getTokenID()).thenReturn("revoked-token-id");
        var identity = QuarkusSecurityIdentity.builder().setPrincipal(jwt).addRole("PLAYER").build();
        RevokedAccessTokenRepository revoked = mock(RevokedAccessTokenRepository.class);
        when(revoked.existsByJti("revoked-token-id")).thenReturn(true);

        UserRoleIdentityAugmentor augmentor = new UserRoleIdentityAugmentor();
        augmentor.revokedTokenRepository = revoked;
        augmentor.userRoleRepository = mock(UserRoleRepository.class);

        assertThrows(AuthenticationFailedException.class, () -> augmentor.augment(identity));
        verifyNoInteractions(augmentor.userRoleRepository);
    }

}
