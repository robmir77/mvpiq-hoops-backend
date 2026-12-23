package com.mvpiq.resource.notification;

import com.mvpiq.dto.notification.DeviceTokenDTO;
import com.mvpiq.repositories.DeviceTokenRepository;
import com.mvpiq.security.RoleBasedSecurityService;
import jakarta.ws.rs.ForbiddenException;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

class DeviceTokenResourceTest {
    @Test
    void rejectsRegistrationForAnotherUser() {
        UUID current = UUID.randomUUID();
        UUID other = UUID.randomUUID();
        RoleBasedSecurityService security = mock(RoleBasedSecurityService.class);
        DeviceTokenRepository repository = mock(DeviceTokenRepository.class);
        DeviceTokenResource resource = new DeviceTokenResource();
        resource.securityService = security;
        resource.deviceTokenRepository = repository;
        when(security.getCurrentUserId()).thenReturn(current);

        DeviceTokenDTO dto = DeviceTokenDTO.builder().userId(other).token("device-token")
                .platform(com.mvpiq.enums.DevicePlatform.ANDROID).build();

        assertThrows(ForbiddenException.class, () -> resource.registerDeviceToken(dto));
        verifyNoInteractions(repository);
    }

    @Test
    void rejectsListingAnotherUsersDeviceTokens() {
        UUID current = UUID.randomUUID();
        UUID other = UUID.randomUUID();
        RoleBasedSecurityService security = mock(RoleBasedSecurityService.class);
        DeviceTokenRepository repository = mock(DeviceTokenRepository.class);
        DeviceTokenResource resource = new DeviceTokenResource();
        resource.securityService = security;
        resource.deviceTokenRepository = repository;
        when(security.getCurrentUserId()).thenReturn(current);

        assertThrows(ForbiddenException.class, () -> resource.getUserDeviceTokens(other, null));
        verifyNoInteractions(repository);
    }
}
