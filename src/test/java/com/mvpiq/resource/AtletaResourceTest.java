package com.mvpiq.resource;

import com.mvpiq.model.Player;
import com.mvpiq.repositories.PlayerRepository;
import com.mvpiq.security.RoleBasedSecurityService;
import com.mvpiq.service.PlayerPositionService;
import com.mvpiq.service.SupabaseStorageService;
import jakarta.ws.rs.core.Response;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.*;

class AtletaResourceTest {
    @Test
    void legacyAthleteEndpointHidesPrivateProfiles() {
        UUID playerId = UUID.randomUUID();
        Player player = new Player();
        player.setId(playerId);
        player.setPublicProfile(false);
        player.setPositions(new ArrayList<>());

        PlayerRepository repository = mock(PlayerRepository.class);
        RoleBasedSecurityService security = mock(RoleBasedSecurityService.class);
        AtletaResource resource = new AtletaResource();
        resource.playerRepository = repository;
        resource.securityService = security;
        resource.playerPositionService = mock(PlayerPositionService.class);
        resource.supabaseStorageService = mock(SupabaseStorageService.class);
        when(repository.findByIdOptional(playerId)).thenReturn(java.util.Optional.of(player));
        when(security.isOwner(playerId)).thenReturn(false);
        when(security.hasRole(com.mvpiq.enums.UserRole.ADMIN)).thenReturn(false);

        Response response = resource.getAthleteProfile(playerId);

        assertEquals(404, response.getStatus());
    }
}
