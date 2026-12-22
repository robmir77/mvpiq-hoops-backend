package com.mvpiq.service;

import com.mvpiq.enums.UserRole;
import com.mvpiq.model.NavigationSection;
import com.mvpiq.repositories.RolePermissionRepository;
import com.mvpiq.security.RoleBasedSecurityService;
import jakarta.ws.rs.ForbiddenException;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class NavigationServiceTest {

    @Test
    void returnsOnlySectionsForTheSelectedAssignedRole() {
        NavigationSection playerSection = NavigationSection.builder()
                .sectionKey("player_workouts")
                .title("Workout")
                .sortOrder(1)
                .active(true)
                .build();
        RolePermissionRepository permissions = mock(RolePermissionRepository.class);
        RoleBasedSecurityService security = mock(RoleBasedSecurityService.class);
        when(security.isAnonymous()).thenReturn(false);
        when(security.hasAssignedRole(UserRole.PLAYER)).thenReturn(true);
        when(permissions.findAccessibleSectionsByRole(UserRole.PLAYER)).thenReturn(List.of(playerSection));

        NavigationService service = new NavigationService();
        service.permissionRepository = permissions;
        service.securityService = security;

        List<NavigationService.NavigationItem> result = service.getAccessibleSections(UserRole.PLAYER);

        assertEquals(1, result.size());
        assertEquals("player_workouts", result.get(0).getId());
        assertTrue(result.get(0).getAccessible());
        verify(permissions, times(2)).findAccessibleSectionsByRole(UserRole.PLAYER);
        verify(permissions, never()).findAccessibleSectionsByRole(UserRole.TRAINER);
    }

    @Test
    void rejectsASelectedRoleThatIsNotAssignedToTheAccount() {
        RolePermissionRepository permissions = mock(RolePermissionRepository.class);
        RoleBasedSecurityService security = mock(RoleBasedSecurityService.class);
        when(security.isAnonymous()).thenReturn(false);
        when(security.hasAssignedRole(UserRole.TRAINER)).thenReturn(false);

        NavigationService service = new NavigationService();
        service.permissionRepository = permissions;
        service.securityService = security;

        assertThrows(ForbiddenException.class, () -> service.getAccessibleSections(UserRole.TRAINER));
        verifyNoInteractions(permissions);
    }
}
