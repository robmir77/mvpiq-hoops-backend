package com.mvpiq.resource;

import com.mvpiq.repositories.AthleteBadgeRepository;
import com.mvpiq.security.RoleBasedSecurityService;
import com.mvpiq.service.*;
import jakarta.ws.rs.ForbiddenException;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

class GamificationResourceTest {
    @Test
    void rejectsGamificationDataForAnotherPlayer() {
        UUID current = UUID.randomUUID();
        UUID other = UUID.randomUUID();
        RoleBasedSecurityService security = mock(RoleBasedSecurityService.class);
        AchievementService achievements = mock(AchievementService.class);
        GamificationEngine engine = mock(GamificationEngine.class);
        ProgressTrackingService progress = mock(ProgressTrackingService.class);
        GamificationResource resource = new GamificationResource();
        resource.securityService = security;
        resource.achievementService = achievements;
        resource.gamificationEngine = engine;
        resource.progressTrackingService = progress;
        resource.athleteBadgeRepository = mock(AthleteBadgeRepository.class);
        when(security.getCurrentUserId()).thenReturn(current);
        when(security.hasRole(com.mvpiq.enums.UserRole.ADMIN)).thenReturn(false);

        assertThrows(ForbiddenException.class, () -> resource.getPlayerBadges(other));
        verifyNoInteractions(achievements, engine, progress);
    }
}
