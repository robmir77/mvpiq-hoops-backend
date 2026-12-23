package com.mvpiq.resource;

import com.mvpiq.enums.UserRole;
import com.mvpiq.security.RoleBasedSecurityService;
import com.mvpiq.security.AthleteDataAccessPolicy;
import com.mvpiq.service.TrainerService;
import jakarta.ws.rs.ForbiddenException;
import org.junit.jupiter.api.Test;
import jakarta.ws.rs.core.Response;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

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
    @Test
    void privateAthleteDataRequiresFormalAssignmentNotJustFollow() {
        UUID trainerId = UUID.randomUUID();
        UUID playerId = UUID.randomUUID();
        RoleBasedSecurityService security = mock(RoleBasedSecurityService.class);
        TrainerService service = mock(TrainerService.class);
        AthleteDataAccessPolicy policy = mock(AthleteDataAccessPolicy.class);
        TrainerResource resource = new TrainerResource();
        resource.securityService = security;
        resource.trainerService = service;
        resource.athleteDataAccessPolicy = policy;

        when(security.getCurrentUserId()).thenReturn(trainerId);
        when(policy.canTrainerAccess(trainerId, playerId)).thenReturn(false);
        when(security.hasRole(UserRole.TRAINER)).thenReturn(true);

        when(service.getTrainerPlayersProgress(trainerId)).thenReturn(java.util.List.of());

        Response progress = resource.getTrainerPlayersProgress(trainerId);
        Response details = resource.getPlayerDetailsForTrainer(playerId, trainerId);
        Response feedback = resource.addPlayerFeedback(Map.of(
                "trainerId", trainerId.toString(),
                "playerId", playerId.toString(),
                "feedback", "private note"));

        assertEquals(200, progress.getStatus());
        assertEquals(403, details.getStatus());
        assertEquals(403, feedback.getStatus());
        verify(service).getTrainerPlayersProgress(trainerId);
        verify(service, never()).getPlayerDetailsForTrainer(any(), any());
        verify(service, never()).addPlayerFeedback(any(), any(), any());
    }

}
