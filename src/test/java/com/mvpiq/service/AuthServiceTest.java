package com.mvpiq.service;

import com.mvpiq.dto.RegisterDTO;
import com.mvpiq.enums.UserRole;
import com.mvpiq.repositories.*;
import jakarta.ws.rs.ForbiddenException;
import org.junit.jupiter.api.Test;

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
}
