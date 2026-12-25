package com.mvpiq.service;

import com.mvpiq.dto.LoginDTO;
import com.mvpiq.dto.LoginResponseDTO;
import com.mvpiq.dto.RegisterDTO;
import com.mvpiq.enums.UserRole;
import com.mvpiq.model.Player;
import com.mvpiq.model.Role;
import com.mvpiq.model.User;
import com.mvpiq.model.UserRoleAssignment;
import com.mvpiq.repositories.AthleteGoalsRepository;
import com.mvpiq.repositories.PlayerRepository;
import com.mvpiq.repositories.RoleRepository;
import com.mvpiq.repositories.UserRepository;
import com.mvpiq.repositories.UserRoleRepository;
import com.mvpiq.repositories.RevokedAccessTokenRepository;
import com.mvpiq.security.PasswordUtils;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import jakarta.ws.rs.ForbiddenException;
import jakarta.ws.rs.NotAuthorizedException;
import jakarta.ws.rs.BadRequestException;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.ServiceUnavailableException;
import java.time.Duration;

import java.util.Comparator;
import java.util.List;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

@ApplicationScoped
public class AuthService {

    @Inject
    UserRepository userRepository;

    @Inject
    TokenService tokenService;

    @Inject
    PlayerRepository playerRepository;

    @Inject
    AthleteGoalsRepository athleteGoalsRepository;

    @Inject
    RoleRepository roleRepository;

    @Inject
    UserRoleRepository userRoleRepository;

    @Inject
    RevokedAccessTokenRepository revokedTokenRepository;

    @Inject EmailActionTokenService emailActionTokenService;
    @Inject EmailDeliveryService emailDeliveryService;

    @Transactional
    public LoginResponseDTO register(RegisterDTO dto) {

        if (dto.getRole() != null && dto.getRole() != UserRole.PLAYER) {
            throw new ForbiddenException("Professional roles require administrator assignment and verification");
        }
        UserRole requestedRole = UserRole.PLAYER;

        if (dto.getUsername() == null || dto.getUsername().isBlank()
                || dto.getEmail() == null || dto.getEmail().isBlank()
                || dto.getPassword() == null || dto.getPassword().length() < 8
                || dto.getPassword().length() > 128 || dto.getBirthDate() == null
                || dto.getBirthDate().isAfter(java.time.LocalDate.now())) {
            throw new BadRequestException("Registration details are invalid");
        }

        String username = dto.getUsername().trim().toLowerCase(java.util.Locale.ROOT);
        String email = dto.getEmail().trim().toLowerCase(java.util.Locale.ROOT);
        if (!username.matches("^[A-Za-z0-9._-]{3,30}$")
                || email.length() > 100 || !email.matches("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$")) {
            throw new BadRequestException("Registration details are invalid");
        }
        if (userRepository.findByEmail(email).isPresent()) {
            throw new WebApplicationException("Email already in use", 409);
        }
        if (userRepository.findByUsername(username).isPresent()) {
            throw new WebApplicationException("Username already in use", 409);
        }

        String hashedPassword = PasswordUtils.hashWithSaltString(dto.getPassword());

        User user;

        if (requestedRole == UserRole.PLAYER) {
            Player player = new Player();
            player.setUsername(username);
            player.setEmail(email);
            player.setDisplayName(dto.getDisplayName() == null || dto.getDisplayName().isBlank() ? null : dto.getDisplayName().trim());
            player.setBirthDate(dto.getBirthDate());
            player.setPasswordHash(hashedPassword);
            player.setPublicProfile(false);
            player.setCreatedAt(java.time.OffsetDateTime.now());
            player.setUpdatedAt(java.time.OffsetDateTime.now());
            playerRepository.persist(player);
            user = player;
        } else {
            user = new User();
            user.setUsername(dto.getUsername());
            user.setEmail(dto.getEmail());
            user.setDisplayName(dto.getDisplayName());
            user.setPasswordHash(hashedPassword);
            user.setPublicProfile(false);
            user.setCreatedAt(java.time.OffsetDateTime.now());
            user.setUpdatedAt(java.time.OffsetDateTime.now());
            userRepository.persist(user);
        }

        Role role = roleRepository.findByCode(requestedRole.name())
                .orElseThrow(() -> new RuntimeException("Role not found: " + requestedRole.name()));

        UserRoleAssignment userRole = new UserRoleAssignment();
        userRole.setUser(user);
        userRole.setRole(role);
        userRoleRepository.persist(userRole);

        emailDeliveryService.requireConfigured();
        String verificationCode = emailActionTokenService.issue(user, EmailActionTokenService.EMAIL_VERIFICATION, Duration.ofHours(24));
        emailDeliveryService.sendVerification(user.getEmail(), verificationCode);

        String token = null;

        boolean hasGoals = athleteGoalsRepository.countByPlayerId(user.getId()) > 0;

        return LoginResponseDTO.builder()
                .token(token)
                .id(user.getId())
                .username(user.getUsername())
                .email(user.getEmail())
                .displayName(user.getDisplayName())
                .role(requestedRole)
                .roles(List.of(requestedRole))
                .activeRole(requestedRole)
                .verified(user.getVerified())
                .hasGoals(hasGoals)
                .build();
    }

    @Transactional
    public LoginResponseDTO login(LoginDTO dto) {

        User user = userRepository.findByEmail(dto.getEmail())
                .orElseThrow(() -> new NotAuthorizedException("Invalid credentials"));

        if (!PasswordUtils.verifyWithSaltString(dto.getPassword(), user.getPasswordHash())
                || user.getDeletedAt() != null || !"ACTIVE".equals(user.getStatus())) {
            throw new NotAuthorizedException("Invalid credentials");
        }
        if (emailDeliveryService.isEnabled() && !Boolean.TRUE.equals(user.getVerified())) {
            throw new ForbiddenException("Email verification required");
        }

        List<UserRole> assignedRoles = userRoleRepository.findByUserId(user.getId()).stream()
                .map(UserRoleAssignment::getRole)
                .map(Role::getCode)
                .map(code -> {
                    try {
                        return UserRole.valueOf(code);
                    } catch (IllegalArgumentException ex) {
                        return null;
                    }
                })
                .filter(role -> role != null)
                .distinct()
                .sorted(Comparator.comparingInt(AuthService::rolePriority))
                .toList();

        if (assignedRoles.isEmpty()) {
            throw new RuntimeException("User has no valid roles assigned");
        }

        // Default to the athlete context when available; the user can switch later.
        // This is a UI default only: backend authorization still checks database roles.
        UserRole activeRole = assignedRoles.get(0);

        String token = tokenService.issueAccessToken(user.getId(), activeRole);

        boolean hasGoals = athleteGoalsRepository.countByPlayerId(user.getId()) > 0;

        return LoginResponseDTO.builder()
                .token(token)
                .id(user.getId())
                .username(user.getUsername())
                .email(user.getEmail())
                .displayName(user.getDisplayName())
                .role(activeRole)
                .roles(assignedRoles)
                .activeRole(activeRole)
                .verified(user.getVerified())
                .hasGoals(hasGoals)
                .build();
    }

    @Transactional
    public void verifyEmail(String email, String code) {
        User user = userRepository.findByEmail(email.trim().toLowerCase(java.util.Locale.ROOT))
                .orElseThrow(() -> new NotAuthorizedException("Invalid verification code"));
        if (user.getDeletedAt() != null || !"ACTIVE".equals(user.getStatus()))
            throw new NotAuthorizedException("Invalid verification code");
        if (Boolean.TRUE.equals(user.getVerified())) return;
        if (!emailActionTokenService.consume(user, EmailActionTokenService.EMAIL_VERIFICATION, code))
            throw new NotAuthorizedException("Invalid or expired verification code");
        user.setVerified(true);
        user.setVerifiedAt(OffsetDateTime.now());
    }

    @Transactional
    public void resendVerification(String email) {
        emailDeliveryService.requireConfigured();
        userRepository.findByEmail(email.trim().toLowerCase(java.util.Locale.ROOT)).ifPresent(user -> {
            if (!Boolean.TRUE.equals(user.getVerified()) && user.getDeletedAt() == null && "ACTIVE".equals(user.getStatus())) {
                String code = emailActionTokenService.issue(user, EmailActionTokenService.EMAIL_VERIFICATION, Duration.ofHours(24));
                emailDeliveryService.sendVerification(user.getEmail(), code);
            }
        });
    }

    @Transactional
    public void requestPasswordReset(String email) {
        emailDeliveryService.requireConfigured();
        userRepository.findByEmail(email.trim().toLowerCase(java.util.Locale.ROOT)).ifPresent(user -> {
            if (user.getDeletedAt() == null && "ACTIVE".equals(user.getStatus())) {
                String code = emailActionTokenService.issue(user, EmailActionTokenService.PASSWORD_RESET, Duration.ofMinutes(60));
                emailDeliveryService.sendPasswordReset(user.getEmail(), code);
            }
        });
    }

    @Transactional
    public void resetPassword(String email, String code, String newPassword) {
        if (newPassword == null || newPassword.length() < 8 || newPassword.length() > 128)
            throw new BadRequestException("Password must contain 8 to 128 characters");
        User user = userRepository.findByEmail(email.trim().toLowerCase(java.util.Locale.ROOT))
                .orElseThrow(() -> new NotAuthorizedException("Invalid or expired reset code"));
        if (user.getDeletedAt() != null || !"ACTIVE".equals(user.getStatus())
                || !emailActionTokenService.consume(user, EmailActionTokenService.PASSWORD_RESET, code))
            throw new NotAuthorizedException("Invalid or expired reset code");
        user.setPasswordHash(PasswordUtils.hashWithSaltString(newPassword));
        // A successful one-time reset code proves control of the registered email address.
        user.setVerified(true);
        user.setVerifiedAt(OffsetDateTime.now());
        emailActionTokenService.invalidateAll(user.getId(), EmailActionTokenService.PASSWORD_RESET);
        emailActionTokenService.invalidateAll(user.getId(), EmailActionTokenService.EMAIL_VERIFICATION);
    }

    private static int rolePriority(UserRole role) {
        return switch (role) {
            case PLAYER -> 0;
            case TRAINER -> 1;
            case SCOUT -> 2;
            case CREATOR -> 3;
            case GUEST -> 4;
            case ADMIN -> 5;
        };
    }

    @Transactional
    public void logout(String tokenId, UUID userId, long expirationEpochSeconds) {
        // Legacy tokens issued before jti support remain usable until their natural expiry.
        if (tokenId == null || tokenId.isBlank()) return;
        if (userId == null) throw new ForbiddenException("The access token subject is invalid");
        OffsetDateTime expiresAt = OffsetDateTime.ofInstant(Instant.ofEpochSecond(expirationEpochSeconds), ZoneOffset.UTC);
        if (!expiresAt.isAfter(OffsetDateTime.now())) return;
        revokedTokenRepository.deleteExpired(OffsetDateTime.now());
        revokedTokenRepository.revoke(tokenId, userId, expiresAt, OffsetDateTime.now());
    }
}
