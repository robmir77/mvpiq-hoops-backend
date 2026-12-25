package com.mvpiq.resource;

import com.mvpiq.dto.PlayerDTO;
import com.mvpiq.enums.UserRole;
import com.mvpiq.model.Player;
import com.mvpiq.repositories.PlayerRepository;
import com.mvpiq.security.RoleBasedSecurityService;
import com.mvpiq.service.SupabaseStorageService;
import com.mvpiq.service.PlayerPositionService;
import jakarta.ws.rs.BadRequestException;
import jakarta.ws.rs.core.Response;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class PlayerResourceTest {

    @Test
    void ownerCanUpdateBirthDateThroughPlayerResource() {
        UUID playerId = UUID.randomUUID();
        LocalDate birthDate = LocalDate.of(2009, 6, 14);
        Player player = new Player();
        player.setId(playerId);
        player.setPositions(new ArrayList<>());

        PlayerRepository repository = mock(PlayerRepository.class);
        RoleBasedSecurityService security = mock(RoleBasedSecurityService.class);
        PlayerResource resource = new PlayerResource();
        resource.playerRepository = repository;
        resource.securityService = security;
        resource.playerPositionService = mock(PlayerPositionService.class);
        when(repository.findById(playerId)).thenReturn(player);
        when(security.isOwner(playerId)).thenReturn(true);

        PlayerDTO request = new PlayerDTO();
        request.setBirthDate(birthDate);

        Response response = resource.updatePlayer(playerId, request);

        assertEquals(200, response.getStatus());
        assertEquals(birthDate, player.getBirthDate());
    }

    @Test
    void ownerCannotSetBirthDateInTheFuture() {
        UUID playerId = UUID.randomUUID();
        Player player = new Player();
        player.setId(playerId);
        player.setPositions(new ArrayList<>());

        PlayerRepository repository = mock(PlayerRepository.class);
        RoleBasedSecurityService security = mock(RoleBasedSecurityService.class);
        PlayerResource resource = new PlayerResource();
        resource.playerRepository = repository;
        resource.securityService = security;
        resource.playerPositionService = mock(PlayerPositionService.class);
        when(repository.findById(playerId)).thenReturn(player);
        when(security.isOwner(playerId)).thenReturn(true);

        PlayerDTO request = new PlayerDTO();
        request.setBirthDate(LocalDate.now().plusDays(1));

        assertThrows(BadRequestException.class, () -> resource.updatePlayer(playerId, request));
    }

    @Test
    void publicProfileReturnsOnlySportsIdentityFields() {
        UUID playerId = UUID.randomUUID();
        Player player = new Player();
        player.setId(playerId);
        player.setUsername("athlete");
        player.setDisplayName("Athlete");
        player.setPublicProfile(true);
        player.setBirthDate(LocalDate.of(2008, 4, 12));
        player.setHeightCm((short) 190);
        player.setWeightKg((short) 80);
        player.setCity("Private City");
        player.setGender("M");
        player.setBio("Private bio");
        player.setPositions(new ArrayList<>());

        PlayerRepository repository = mock(PlayerRepository.class);
        RoleBasedSecurityService security = mock(RoleBasedSecurityService.class);
        PlayerResource resource = new PlayerResource();
        resource.playerRepository = repository;
        resource.securityService = security;
        resource.supabaseStorageService = mock(SupabaseStorageService.class);

        when(repository.findById(playerId)).thenReturn(player);
        when(security.isOwner(playerId)).thenReturn(false);
        when(security.hasRole(UserRole.ADMIN)).thenReturn(false);

        Response response = resource.getPlayer(playerId);

        assertEquals(200, response.getStatus());
        PlayerDTO dto = (PlayerDTO) response.getEntity();
        assertEquals("Athlete", dto.getDisplayName());
        assertNull(dto.getBirthDate());
        assertNull(dto.getHeightCm());
        assertNull(dto.getWeightKg());
        assertNull(dto.getCity());
        assertNull(dto.getGender());
        assertNull(dto.getBio());
    }

    @Test
    void privateProfileIsNotVisibleToAnotherAuthenticatedUser() {
        UUID playerId = UUID.randomUUID();
        Player player = new Player();
        player.setId(playerId);
        player.setPublicProfile(false);

        PlayerRepository repository = mock(PlayerRepository.class);
        RoleBasedSecurityService security = mock(RoleBasedSecurityService.class);
        PlayerResource resource = new PlayerResource();
        resource.playerRepository = repository;
        resource.securityService = security;

        when(repository.findById(playerId)).thenReturn(player);
        when(security.isOwner(playerId)).thenReturn(false);
        when(security.hasRole(UserRole.ADMIN)).thenReturn(false);

        assertEquals(404, resource.getPlayer(playerId).getStatus());
    }
}
