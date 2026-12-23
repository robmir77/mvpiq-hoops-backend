package com.mvpiq.service;

import com.mvpiq.dto.AddHighlightRequest;
import com.mvpiq.dto.PlayerCvDTO;
import com.mvpiq.model.MediaAsset;
import com.mvpiq.model.Player;
import com.mvpiq.model.PlayerCv;
import com.mvpiq.model.PlayerCvHighlight;
import com.mvpiq.repositories.MediaAssetRepository;
import com.mvpiq.repositories.PlayerCvHighlightRepository;
import com.mvpiq.repositories.PlayerCvRepository;
import com.mvpiq.repositories.PlayerCvTeamRepository;
import com.mvpiq.repositories.PlayerRepository;
import jakarta.ws.rs.BadRequestException;
import jakarta.ws.rs.ForbiddenException;
import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class PlayerCvServiceTest {

    @Test
    void readingMissingCvDoesNotCreateOrPersistOne() {
        UUID playerId = UUID.randomUUID();
        PlayerCvRepository cvs = mock(PlayerCvRepository.class);
        PlayerRepository players = mock(PlayerRepository.class);
        PlayerCvService service = new PlayerCvService();
        service.cvRepository = cvs;
        service.playerRepository = players;

        when(cvs.findByPlayerIdNativeQuery(playerId)).thenReturn(Optional.empty());
        when(players.findByIdOptional(playerId)).thenReturn(Optional.of(mock(Player.class)));

        PlayerCvDTO result = service.getCv(playerId);

        assertNotNull(result);
        assertTrue(result.getTeams().isEmpty());
        assertTrue(result.getHighlights().isEmpty());
        assertFalse(result.getSharing().isShareEnabled());
        verify(cvs, never()).persist(any(PlayerCv.class));
    }

    @Test
    void rejectsAddingMediaOwnedByAnotherAthlete() {
        UUID playerId = UUID.randomUUID();
        UUID otherOwner = UUID.randomUUID();
        UUID mediaId = UUID.randomUUID();
        PlayerCv cv = PlayerCv.builder().id(UUID.randomUUID()).build();
        PlayerCvRepository cvs = mock(PlayerCvRepository.class);
        MediaAssetRepository media = mock(MediaAssetRepository.class);
        PlayerCvService service = new PlayerCvService();
        service.cvRepository = cvs;
        service.mediaAssetRepository = media;
        service.highlightRepository = mock(PlayerCvHighlightRepository.class);

        when(cvs.findByPlayerIdNativeQuery(playerId)).thenReturn(Optional.of(cv));
        when(media.findByIdOptional(mediaId)).thenReturn(Optional.of(MediaAsset.builder().ownerId(otherOwner).build()));

        AddHighlightRequest request = new AddHighlightRequest();
        request.setTitle("Highlight");
        request.setMediaId(mediaId.toString());

        assertThrows(ForbiddenException.class, () -> service.addHighlight(playerId, request));
        verify(service.highlightRepository, never()).persist(any(PlayerCvHighlight.class));
    }

    @Test
    void rejectsJavascriptUrlInPublicCvHighlight() {
        UUID playerId = UUID.randomUUID();
        PlayerCv cv = PlayerCv.builder().id(UUID.randomUUID()).build();
        PlayerCvRepository cvs = mock(PlayerCvRepository.class);
        MediaAssetRepository media = mock(MediaAssetRepository.class);
        PlayerCvService service = new PlayerCvService();
        service.cvRepository = cvs;
        service.mediaAssetRepository = media;

        when(cvs.findByPlayerIdNativeQuery(playerId)).thenReturn(Optional.of(cv));

        AddHighlightRequest request = new AddHighlightRequest();
        request.setTitle("Unsafe");
        request.setExternalUrl("javascript:alert(1)");

        assertThrows(BadRequestException.class, () -> service.addHighlight(playerId, request));
        verify(media, never()).persist(any(MediaAsset.class));
    }
    @Test
    void enablingSharingRotatesThePublicCapabilityToken() {
        UUID playerId = UUID.randomUUID();
        UUID previousToken = UUID.randomUUID();
        PlayerCv cv = PlayerCv.builder().id(UUID.randomUUID()).shareToken(previousToken).shareEnabled(false).build();
        PlayerCvRepository cvs = mock(PlayerCvRepository.class);
        PlayerCvService service = new PlayerCvService();
        service.cvRepository = cvs;
        when(cvs.findByPlayerIdNativeQuery(playerId)).thenReturn(Optional.of(cv));

        var sharing = service.enableSharing(playerId);

        assertTrue(sharing.isShareEnabled());
        assertNotNull(sharing.getShareToken());
        assertNotEquals(previousToken.toString(), sharing.getShareToken());
    }

    @Test
    void disablingSharingRotatesTheTokenAndRevokesThePreviousLink() {
        UUID playerId = UUID.randomUUID();
        UUID previousToken = UUID.randomUUID();
        PlayerCv cv = PlayerCv.builder().id(UUID.randomUUID()).shareToken(previousToken).shareEnabled(true).build();
        PlayerCvRepository cvs = mock(PlayerCvRepository.class);
        PlayerCvService service = new PlayerCvService();
        service.cvRepository = cvs;
        when(cvs.findByPlayerIdNativeQuery(playerId)).thenReturn(Optional.of(cv));

        var sharing = service.disableSharing(playerId);

        assertFalse(sharing.isShareEnabled());
        assertNotEquals(previousToken.toString(), sharing.getShareToken());
        assertNull(sharing.getPublicUrl());
    }

    @Test
    void rejectsExpiredPublicCvShareTokens() {
        UUID token = UUID.randomUUID();
        PlayerCv expired = PlayerCv.builder()
                .id(UUID.randomUUID())
                .shareToken(token)
                .shareEnabled(true)
                .publicUpdatedAt(java.time.OffsetDateTime.now().minusDays(31))
                .build();
        PlayerCvRepository cvs = mock(PlayerCvRepository.class);
        PlayerCvService service = new PlayerCvService();
        service.cvRepository = cvs;
        service.cvTokenValidityDays = 30;
        when(cvs.findByShareTokenAndEnabled(token)).thenReturn(Optional.of(expired));

        assertThrows(jakarta.ws.rs.NotFoundException.class, () -> service.getPublicCv(token));
    }

}
