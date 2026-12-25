package com.mvpiq.service;

import com.mvpiq.dto.LoginDTO;
import com.mvpiq.dto.RegisterDTO;
import com.mvpiq.enums.UserRole;
import com.mvpiq.model.User;
import com.mvpiq.model.Player;
import com.mvpiq.model.Role;
import com.mvpiq.model.UserRoleAssignment;
import com.mvpiq.repositories.*;
import com.mvpiq.security.PasswordUtils;
import jakarta.ws.rs.ForbiddenException;
import jakarta.ws.rs.NotAuthorizedException;
import jakarta.ws.rs.BadRequestException;
import jakarta.ws.rs.WebApplicationException;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.Optional;
import java.time.LocalDate;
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
    void validRegistrationCreatesCanonicalPlayerAccountAndSendsVerificationCode() {
        AuthService service = new AuthService();
        service.userRepository = mock(UserRepository.class);
        service.playerRepository = mock(PlayerRepository.class);
        service.athleteGoalsRepository = mock(AthleteGoalsRepository.class);
        service.roleRepository = mock(RoleRepository.class);
        service.userRoleRepository = mock(UserRoleRepository.class);
        service.tokenService = mock(TokenService.class);
        service.emailActionTokenService = mock(EmailActionTokenService.class);
        service.emailDeliveryService = mock(EmailDeliveryService.class);
        when(service.emailActionTokenService.issue(any(User.class), eq(EmailActionTokenService.EMAIL_VERIFICATION), any())).thenReturn("12345678");
        UUID playerId = UUID.randomUUID();
        when(service.userRepository.findByEmail("new.player@example.invalid")).thenReturn(Optional.empty());
        when(service.userRepository.findByUsername("new-player")).thenReturn(Optional.empty());
        when(service.roleRepository.findByCode("PLAYER")).thenReturn(Optional.of(Role.builder().code("PLAYER").build()));
        when(service.athleteGoalsRepository.countByPlayerId(playerId)).thenReturn(0L);
        doAnswer(invocation -> { ((Player) invocation.getArgument(0)).setId(playerId); return null; })
                .when(service.playerRepository).persist((Player) any());
        var response = service.register(RegisterDTO.builder()
                .username(" New-Player ").email(" New.Player@Example.Invalid ")
                .password("StrongPass123").displayName(" New Player ").birthDate(LocalDate.of(2008, 6, 15)).build());
        assertEquals(playerId, response.getId());
        assertEquals("new-player", response.getUsername());
        assertEquals("new.player@example.invalid", response.getEmail());
        assertEquals(UserRole.PLAYER, response.getRole());
        assertEquals(null, response.getToken());
        assertEquals(Boolean.FALSE, response.getVerified());
        verify(service.emailDeliveryService).requireConfigured();
        verify(service.emailDeliveryService).sendVerification("new.player@example.invalid", "12345678");
        ArgumentCaptor<Player> playerCaptor = ArgumentCaptor.forClass(Player.class);
        verify(service.playerRepository).persist(playerCaptor.capture());
        Player createdPlayer = playerCaptor.getValue();
        assertEquals("new-player", createdPlayer.getUsername());
        assertEquals("new.player@example.invalid", createdPlayer.getEmail());
        assertEquals("New Player", createdPlayer.getDisplayName());
        org.junit.jupiter.api.Assertions.assertNotEquals("StrongPass123", createdPlayer.getPasswordHash());
        assertEquals(Boolean.FALSE, createdPlayer.getPublicProfile());
        assertEquals(LocalDate.of(2008, 6, 15), createdPlayer.getBirthDate());

        ArgumentCaptor<UserRoleAssignment> assignmentCaptor = ArgumentCaptor.forClass(UserRoleAssignment.class);
        verify(service.userRoleRepository).persist(assignmentCaptor.capture());
        assertEquals("PLAYER", assignmentCaptor.getValue().getRole().getCode());
        assertEquals(playerId, assignmentCaptor.getValue().getUser().getId());
    }

    @Test
    void registrationRejectsMissingOrFutureBirthDateBeforeRepositoryAccess() {
        AuthService service = new AuthService();
        service.userRepository = mock(UserRepository.class);
        service.playerRepository = mock(PlayerRepository.class);
        service.athleteGoalsRepository = mock(AthleteGoalsRepository.class);
        service.roleRepository = mock(RoleRepository.class);
        service.userRoleRepository = mock(UserRoleRepository.class);
        RegisterDTO missing = RegisterDTO.builder().username("new-player").email("new-player@example.invalid").password("StrongPass123").build();
        RegisterDTO future = RegisterDTO.builder().username("new-player").email("new-player@example.invalid").password("StrongPass123").birthDate(LocalDate.now().plusDays(1)).build();
        assertThrows(BadRequestException.class, () -> service.register(missing));
        assertThrows(BadRequestException.class, () -> service.register(future));
        verifyNoInteractions(service.userRepository, service.playerRepository, service.athleteGoalsRepository, service.roleRepository, service.userRoleRepository);
    }

    @Test
    void registrationRejectsWeakPasswordBeforeRepositoryAccess() {
        AuthService service = new AuthService();
        service.userRepository = mock(UserRepository.class);
        service.playerRepository = mock(PlayerRepository.class);
        service.athleteGoalsRepository = mock(AthleteGoalsRepository.class);
        service.roleRepository = mock(RoleRepository.class);
        service.userRoleRepository = mock(UserRoleRepository.class);
        RegisterDTO dto = RegisterDTO.builder().username("new-player").email("new-player@example.invalid").password("short").birthDate(LocalDate.of(2000, 1, 1)).build();
        assertThrows(BadRequestException.class, () -> service.register(dto));
        verifyNoInteractions(service.userRepository, service.playerRepository, service.athleteGoalsRepository, service.roleRepository, service.userRoleRepository);
    }

    @Test
    void registrationRejectsDuplicateEmailWithConflict() {
        AuthService service = new AuthService();
        service.userRepository = mock(UserRepository.class);
        service.playerRepository = mock(PlayerRepository.class);
        service.athleteGoalsRepository = mock(AthleteGoalsRepository.class);
        service.roleRepository = mock(RoleRepository.class);
        service.userRoleRepository = mock(UserRoleRepository.class);
        when(service.userRepository.findByEmail("existing@example.invalid")).thenReturn(Optional.of(new User()));
        WebApplicationException exception = assertThrows(WebApplicationException.class, () -> service.register(RegisterDTO.builder().username("new-player").email(" Existing@Example.Invalid ").password("StrongPass123").birthDate(LocalDate.of(2000, 1, 1)).build()));
        assertEquals(409, exception.getResponse().getStatus());
        verify(service.userRepository).findByEmail("existing@example.invalid");
        verify(service.userRepository, never()).findByUsername(anyString());
        verifyNoInteractions(service.playerRepository, service.roleRepository, service.userRoleRepository);
    }

    @Test
    void registrationRejectsDuplicateUsernameWithConflict() {
        AuthService service = new AuthService();
        service.userRepository = mock(UserRepository.class);
        service.playerRepository = mock(PlayerRepository.class);
        service.athleteGoalsRepository = mock(AthleteGoalsRepository.class);
        service.roleRepository = mock(RoleRepository.class);
        service.userRoleRepository = mock(UserRoleRepository.class);
        when(service.userRepository.findByUsername("existing-player")).thenReturn(Optional.of(new User()));
        WebApplicationException exception = assertThrows(WebApplicationException.class, () -> service.register(RegisterDTO.builder().username("Existing-Player").email("new-player@example.invalid").password("StrongPass123").birthDate(LocalDate.of(2000, 1, 1)).build()));
        assertEquals(409, exception.getResponse().getStatus());
        verify(service.userRepository).findByEmail("new-player@example.invalid");
        verify(service.userRepository).findByUsername("existing-player");
        verifyNoInteractions(service.playerRepository, service.roleRepository, service.userRoleRepository);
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
    void loginBlocksUnverifiedAccountsWhenEmailVerificationIsEnabled() {
        AuthService service = serviceWithUserRepository();
        User user = new User();
        user.setId(UUID.randomUUID());
        user.setEmail("unverified@example.invalid");
        user.setPasswordHash(PasswordUtils.hashWithSaltString("correct-password"));
        user.setVerified(false);
        when(service.userRepository.findByEmail("unverified@example.invalid")).thenReturn(Optional.of(user));
        when(service.emailDeliveryService.isEnabled()).thenReturn(true);

        assertThrows(ForbiddenException.class, () -> service.login(LoginDTO.builder()
                .email("unverified@example.invalid").password("correct-password").build()));
        verifyNoInteractions(service.userRoleRepository, service.athleteGoalsRepository);
    }

    @Test
    void verifyEmailConsumesCodeAndMarksAccountVerified() {
        AuthService service = serviceWithUserRepository();
        service.emailActionTokenService = mock(EmailActionTokenService.class);
        User user = new User();
        user.setId(UUID.randomUUID());
        user.setEmail("player@example.invalid");
        user.setStatus("ACTIVE");
        user.setVerified(false);
        when(service.userRepository.findByEmail("player@example.invalid")).thenReturn(Optional.of(user));
        when(service.emailActionTokenService.consume(user, EmailActionTokenService.EMAIL_VERIFICATION, "12345678"))
                .thenReturn(true);

        service.verifyEmail(" PLAYER@example.invalid ", "12345678");

        assertEquals(Boolean.TRUE, user.getVerified());
        org.junit.jupiter.api.Assertions.assertNotNull(user.getVerifiedAt());
    }

    @Test
    void resetPasswordConsumesOneTimeCodeAndReplacesPasswordHash() {
        AuthService service = serviceWithUserRepository();
        service.emailActionTokenService = mock(EmailActionTokenService.class);
        User user = new User();
        user.setId(UUID.randomUUID());
        user.setEmail("player@example.invalid");
        user.setStatus("ACTIVE");
        user.setPasswordHash(PasswordUtils.hashWithSaltString("old-password"));
        when(service.userRepository.findByEmail("player@example.invalid")).thenReturn(Optional.of(user));
        when(service.emailActionTokenService.consume(user, EmailActionTokenService.PASSWORD_RESET, "87654321"))
                .thenReturn(true);

        service.resetPassword("player@example.invalid", "87654321", "new-password-123");

        org.junit.jupiter.api.Assertions.assertTrue(PasswordUtils.verifyWithSaltString("new-password-123", user.getPasswordHash()));
        assertEquals(Boolean.TRUE, user.getVerified());
        org.junit.jupiter.api.Assertions.assertNotNull(user.getVerifiedAt());
        org.junit.jupiter.api.Assertions.assertFalse(PasswordUtils.verifyWithSaltString("old-password", user.getPasswordHash()));
        verify(service.emailActionTokenService).invalidateAll(user.getId(), EmailActionTokenService.PASSWORD_RESET);
        verify(service.emailActionTokenService).invalidateAll(user.getId(), EmailActionTokenService.EMAIL_VERIFICATION);
    }

    @Test
    void logoutPersistsTheCurrentTokenRevocationUntilItsExpiry() {
        AuthService service = serviceWithUserRepository();
        service.revokedTokenRepository = mock(RevokedAccessTokenRepository.class);
        UUID userId = UUID.randomUUID();
        long expiresAt = java.time.Instant.now().plusSeconds(1800).getEpochSecond();

        service.logout("jti-test-123", userId, expiresAt);

        verify(service.revokedTokenRepository).deleteExpired(any());
        verify(service.revokedTokenRepository).revoke(eq("jti-test-123"), eq(userId),
                argThat(value -> value.toEpochSecond() == expiresAt), any());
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
        service.emailDeliveryService = mock(EmailDeliveryService.class);
        return service;
    }
}
