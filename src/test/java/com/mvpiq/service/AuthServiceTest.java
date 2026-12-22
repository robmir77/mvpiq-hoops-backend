package com.mvpiq.service;

import com.mvpiq.dto.LoginDTO;
import com.mvpiq.dto.RegisterDTO;
import com.mvpiq.enums.UserRole;
import com.mvpiq.model.User;
import com.mvpiq.repositories.*;
import com.mvpiq.security.PasswordUtils;
import jakarta.ws.rs.ForbiddenException;
import jakarta.ws.rs.NotAuthorizedException;
import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

class AuthServiceTest {

    @Test
    void publicRegistrationCannotSelfAssignPrivilegedRoles() {
        AuthService service = new AuthService();
        service.userRepository = mock(UserRepository.class);
        service.playerRepository = mock(PlayerRepository.class);
        service.athleteGoalsRepository = mock(AthleteGoalsRepository.class);
        service.roleRepository = mock(RoleRepository.class);
        service.userRoleRepository = mock(UserRoleRepository.class);

        RegisterDTO dto = RegisterDTO.builder()
                .username("new-user")
                .email("new-user@example.invalid")
                .password("not-a-real-password")
                .role(UserRole.ADMIN)
                .build();

        assertThrows(ForbiddenException.class, () -> service.register(dto));
        verifyNoInteractions(service.userRepository, service.playerRepository,
                service.athleteGoalsRepository, service.roleRepository, service.userRoleRepository);
    }

    @Test
    void loginReturns401WhenEmailDoesNotExist() {
        AuthService service = serviceWithUserRepository();
        when(service.userRepository.findByEmail("missing@example.invalid")).thenReturn(Optional.empty());

        NotAuthorizedException exception = assertThrows(NotAuthorizedException.class,
                () -> service.login(LoginDTO.builder()
                        .email("missing@example.invalid")
                        .password("wrong-password")
                        .build()));

        assertEquals(401, exception.getResponse().getStatus());
        verifyNoInteractions(service.userRoleRepository, service.athleteGoalsRepository);
    }

    @Test
    void loginReturns401WhenPasswordIsIncorrect() {
        AuthService service = serviceWithUserRepository();
        User user = new User();
        user.setId(UUID.randomUUID());
        user.setPasswordHash(PasswordUtils.hashWithSaltString("correct-password"));
        when(service.userRepository.findByEmail("player@example.invalid")).thenReturn(Optional.of(user));

        NotAuthorizedException exception = assertThrows(NotAuthorizedException.class,
                () -> service.login(LoginDTO.builder()
                        .email("player@example.invalid")
                        .password("wrong-password")
                        .build()));

        assertEquals(401, exception.getResponse().getStatus());
        verifyNoInteractions(service.userRoleRepository, service.athleteGoalsRepository);
    }

    @Test
    void logoutPersistsTheCurrentTokenRevocationUntilItsExpiry() {
        AuthService service = serviceWithUserRepository();
        service.revokedTokenRepository = mock(RevokedAccessTokenRepository.class);
        UUID userId = UUID.randomUUID();
        long expiresAt = java.time.Instant.now().plusSeconds(1800).getEpochSecond();

        service.logout("jti-test-123", userId, expiresAt);

        verify(service.revokedTokenRepository).deleteExpired(any());
        verify(service.revokedTokenRepository).persist(argThat(token ->
                "jti-test-123".equals(token.getJti())
                        && userId.equals(token.getUserId())
                        && token.getExpiresAt().toEpochSecond() == expiresAt));
    }

    @Test
    void logoutGracefullyAcceptsLegacyTokensWithoutJti() {
        AuthService service = serviceWithUserRepository();
        service.revokedTokenRepository = mock(RevokedAccessTokenRepository.class);

        service.logout(null, UUID.randomUUID(), java.time.Instant.now().plusSeconds(1200).getEpochSecond());

        verifyNoInteractions(service.revokedTokenRepository);
    }

    private AuthService serviceWithUserRepository() {
        AuthService service = new AuthService();
        service.userRepository = mock(UserRepository.class);
        service.userRoleRepository = mock(UserRoleRepository.class);
        service.athleteGoalsRepository = mock(AthleteGoalsRepository.class);
        return service;
    }
}
