package com.mvpiq.resource;

import com.mvpiq.repositories.AthleteGoalsRepository;
import com.mvpiq.repositories.PlayerRepository;
import com.mvpiq.security.RoleBasedSecurityService;
import jakarta.ws.rs.ForbiddenException;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class GoalResourceTest {

    @Test
    void rejectsReadingAnotherPlayersGoals() {
        UUID ownerId = UUID.randomUUID();
        RoleBasedSecurityService security = mock(RoleBasedSecurityService.class);
        AthleteGoalsRepository goals = mock(AthleteGoalsRepository.class);
        GoalResource resource = new GoalResource();
        resource.securityService = security;
        resource.athleteGoalsRepository = goals;

        when(security.isOwner(ownerId)).thenReturn(false);
        when(security.hasRole(com.mvpiq.enums.UserRole.ADMIN)).thenReturn(false);

        assertThrows(ForbiddenException.class, () -> resource.getAthleteGoals(ownerId));
        verifyNoInteractions(goals);
    }

    @Test
    void allowsOwnerToReadOwnGoals() {
        UUID ownerId = UUID.randomUUID();
        RoleBasedSecurityService security = mock(RoleBasedSecurityService.class);
        AthleteGoalsRepository goals = mock(AthleteGoalsRepository.class);
        GoalResource resource = new GoalResource();
        resource.securityService = security;
        resource.athleteGoalsRepository = goals;

        when(security.isOwner(ownerId)).thenReturn(true);
        when(goals.findByPlayerId(ownerId)).thenReturn(java.util.List.of());

        var response = resource.getAthleteGoals(ownerId);

        assertEquals(200, response.getStatus());
        verify(goals).findByPlayerId(ownerId);
    }
}
