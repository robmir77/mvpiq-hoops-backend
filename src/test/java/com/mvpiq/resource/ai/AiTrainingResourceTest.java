package com.mvpiq.resource.ai;

import com.mvpiq.security.RoleBasedSecurityService;
import com.mvpiq.service.ai.AiTrainingService;
import jakarta.ws.rs.ForbiddenException;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

class AiTrainingResourceTest {
    @Test
    void rejectsProgramsForAnotherAthlete() {
        UUID current = UUID.randomUUID();
        UUID other = UUID.randomUUID();
        RoleBasedSecurityService security = mock(RoleBasedSecurityService.class);
        AiTrainingService service = mock(AiTrainingService.class);
        AiTrainingResource resource = new AiTrainingResource();
        resource.securityService = security;
        resource.aiTrainingService = service;
        when(security.getCurrentUserId()).thenReturn(current);
        when(security.hasRole(com.mvpiq.enums.UserRole.ADMIN)).thenReturn(false);

        assertThrows(ForbiddenException.class, () -> resource.getAthleteTrainingPrograms(other));
        verifyNoInteractions(service);
    }
}
