package com.mvpiq.resource;

import com.mvpiq.enums.UserRole;
import com.mvpiq.security.RoleBasedSecurityService;
import com.mvpiq.service.TrainerService;
import jakarta.ws.rs.ForbiddenException;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

class TrainerResourceTest {

    @Test
    void rejectsTrainerIdThatDoesNotMatchAuthenticatedAccount() {
        UUID currentUser = UUID.randomUUID();
        UUID otherTrainer = UUID.randomUUID();
        RoleBasedSecurityService security = mock(RoleBasedSecurityService.class);
        TrainerService service = mock(TrainerService.class);
        TrainerResource resource = new TrainerResource();
        resource.securityService = security;
        resource.trainerService = service;

        when(security.getCurrentUserId()).thenReturn(currentUser);
        when(security.hasRole(UserRole.TRAINER)).thenReturn(true);

        assertThrows(ForbiddenException.class, () -> resource.getTrainerStats(otherTrainer));
        verifyNoInteractions(service);
    }
}
