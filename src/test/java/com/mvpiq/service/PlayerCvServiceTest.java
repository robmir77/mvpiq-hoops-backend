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
import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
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
        service.publicBaseUrl = "https://cv.example.test";
        PlayerRepository players = mock(PlayerRepository.class);
        Player player = activePlayer(playerId);
        when(players.findByIdOptional(playerId)).thenReturn(Optional.of(player));
        service.playerRepository = players;
        configureShareChangeLock(service, playerId);

        when(cvs.findByPlayerIdNativeQuery(playerId)).thenReturn(Optional.of(cv));

        var sharing = service.enableSharing(playerId);

        assertTrue(sharing.isShareEnabled());
        assertNotNull(sharing.getShareToken());
        assertNotEquals(previousToken.toString(), sharing.getShareToken());
    }

    @Test
    void enablingPublicSharingFailsClosedWhenBaseUrlIsNotConfigured() {
        UUID playerId = UUID.randomUUID();
        PlayerCvRepository cvs = mock(PlayerCvRepository.class);
        PlayerRepository players = mock(PlayerRepository.class);
        PlayerCvService service = new PlayerCvService();
        service.cvRepository = cvs;
        service.playerRepository = players;
        when(players.findByIdOptional(playerId)).thenReturn(Optional.of(activePlayer(playerId)));
        configureShareChangeLock(service, playerId);

        assertThrows(BadRequestException.class, () -> service.enableSharing(playerId));
        verifyNoInteractions(cvs);
    }

    @Test
    void publicShareUrlTargetsTheBrowserViewRatherThanTheJsonEndpoint() {
        UUID playerId = UUID.randomUUID();
        PlayerCv cv = PlayerCv.builder().id(UUID.randomUUID()).shareEnabled(false).build();
        PlayerCvRepository cvs = mock(PlayerCvRepository.class);
        PlayerCvService service = new PlayerCvService();
        service.cvRepository = cvs;
        service.publicBaseUrl = "https://cv.example.test";
        PlayerRepository players = mock(PlayerRepository.class);
        when(players.findByIdOptional(playerId)).thenReturn(Optional.of(activePlayer(playerId)));
        service.playerRepository = players;
        configureShareChangeLock(service, playerId);
        when(cvs.findByPlayerIdNativeQuery(playerId)).thenReturn(Optional.of(cv));

        var sharing = service.enableSharing(playerId);

        assertTrue(sharing.isShareEnabled());
        assertEquals("https://cv.example.test/public/cv/" + sharing.getShareToken() + "/view", sharing.getPublicUrl());
    }

    @Test
    void disablingSharingRotatesTheTokenAndRevokesThePreviousLink() {
        UUID playerId = UUID.randomUUID();
        UUID previousToken = UUID.randomUUID();
        PlayerCv cv = PlayerCv.builder().id(UUID.randomUUID()).shareToken(previousToken).shareEnabled(true).build();
        PlayerCvRepository cvs = mock(PlayerCvRepository.class);
        PlayerCvService service = new PlayerCvService();
        service.cvRepository = cvs;
        PlayerRepository players = mock(PlayerRepository.class);
        Player player = activePlayer(playerId);
        when(players.findByIdOptional(playerId)).thenReturn(Optional.of(player));
        service.playerRepository = players;
        configureShareChangeLock(service, playerId);

        when(cvs.findByPlayerIdNativeQuery(playerId)).thenReturn(Optional.of(cv));

        var sharing = service.disableSharing(playerId);

        assertFalse(sharing.isShareEnabled());
        assertNotEquals(previousToken.toString(), sharing.getShareToken());
        assertNull(sharing.getPublicUrl());
    }

    @Test
    void shareCannotBeReenabledAfterAccountSuspensionOrErasure() {
        UUID playerId = UUID.randomUUID();
        PlayerCvRepository cvs = mock(PlayerCvRepository.class);
        PlayerRepository players = mock(PlayerRepository.class);
        EntityManager em = mock(EntityManager.class);
        Query lock = mock(Query.class);
        PlayerCvService service = new PlayerCvService();
        service.cvRepository = cvs;
        service.playerRepository = players;
        service.entityManager = em;
        when(em.createNativeQuery(contains("SELECT id FROM users WHERE id = :playerId AND status = 'ACTIVE' AND deleted_at IS NULL FOR UPDATE")))
                .thenReturn(lock);
        when(lock.setParameter(eq("playerId"), any())).thenReturn(lock);
        when(lock.getSingleResult()).thenThrow(new jakarta.persistence.NoResultException());

        assertThrows(jakarta.ws.rs.NotFoundException.class, () -> service.enableSharing(playerId));

        verify(cvs, never()).findByPlayerIdNativeQuery(playerId);
        verify(cvs, never()).persist(any(PlayerCv.class));
        verifyNoInteractions(players);
    }

    @Test
    void publicCvNeverExposesPrivateSupabaseMediaHighlights() {
        UUID playerId = UUID.randomUUID();
        UUID cvId = UUID.randomUUID();
        UUID token = UUID.randomUUID();
        Player player = new Player();
        player.setId(playerId);
        player.setStatus("ACTIVE");
        PlayerCv cv = PlayerCv.builder().id(cvId).player(player).shareEnabled(true)
                .shareToken(token).publicUpdatedAt(java.time.OffsetDateTime.now()).build();
        MediaAsset privateMedia = MediaAsset.builder().id(UUID.randomUUID()).ownerId(playerId)
                .storageProvider("SUPABASE").storageBucket("private-videos")
                .storagePath(playerId + "/private.mp4").storageUrl("https://storage.example/private.mp4")
                .visibility("PRIVATE").build();
        PlayerCvHighlight highlight = PlayerCvHighlight.builder().id(UUID.randomUUID())
                .cv(cv).media(privateMedia).title("Private training").build();
        PlayerCvRepository cvs = mock(PlayerCvRepository.class);
        PlayerCvTeamRepository teams = mock(PlayerCvTeamRepository.class);
        PlayerCvHighlightRepository highlights = mock(PlayerCvHighlightRepository.class);
        SupabaseStorageService storage = mock(SupabaseStorageService.class);
        MediaPublicationConsentService consent = mock(MediaPublicationConsentService.class);
        PlayerCvService service = new PlayerCvService();
        service.cvRepository = cvs;
        service.teamRepository = teams;
        service.highlightRepository = highlights;
        service.storageService = storage;
        service.publicationConsentService = consent;
        service.privateVideosBucket = "private-videos";
        service.cvTokenValidityDays = 30;

        when(cvs.findByShareTokenAndEnabled(token)).thenReturn(Optional.of(cv));
        when(teams.findByPlayerIdColumn(playerId)).thenReturn(java.util.List.of());
        when(highlights.findByCvId(cvId)).thenReturn(java.util.List.of(highlight));

        PlayerCvDTO result = service.getPublicCv(token);

        assertTrue(result.getHighlights().isEmpty());
        verify(storage, never()).createSignedVideoUrl(anyString(), anyInt(), anyString());
    }

    @Test
    void publicCvHidesLegacyPrivateMediaUrlsWithoutConsent() {
        UUID playerId = UUID.randomUUID();
        UUID cvId = UUID.randomUUID();
        UUID token = UUID.randomUUID();
        Player player = new Player();
        player.setId(playerId);
        player.setStatus("ACTIVE");
        PlayerCv cv = PlayerCv.builder().id(cvId).player(player).shareEnabled(true)
                .shareToken(token).publicUpdatedAt(java.time.OffsetDateTime.now()).build();
        MediaAsset legacyPrivateMedia = MediaAsset.builder().id(UUID.randomUUID()).ownerId(playerId)
                .storageProvider("LEGACY").storageUrl("https://legacy-storage.example/private.mp4")
                .visibility("PRIVATE").build();
        PlayerCvHighlight highlight = PlayerCvHighlight.builder().id(UUID.randomUUID())
                .cv(cv).media(legacyPrivateMedia).title("Legacy private").build();
        PlayerCvRepository cvs = mock(PlayerCvRepository.class);
        PlayerCvTeamRepository teams = mock(PlayerCvTeamRepository.class);
        PlayerCvHighlightRepository highlights = mock(PlayerCvHighlightRepository.class);
        MediaPublicationConsentService consent = mock(MediaPublicationConsentService.class);
        PlayerCvService service = new PlayerCvService();
        service.cvRepository = cvs;
        service.teamRepository = teams;
        service.highlightRepository = highlights;
        service.publicationConsentService = consent;
        service.storageService = mock(SupabaseStorageService.class);
        service.cvTokenValidityDays = 30;

        when(cvs.findByShareTokenAndEnabled(token)).thenReturn(Optional.of(cv));
        when(teams.findByPlayerIdColumn(playerId)).thenReturn(java.util.List.of());
        when(highlights.findByCvId(cvId)).thenReturn(java.util.List.of(highlight));

        PlayerCvDTO result = service.getPublicCv(token);

        assertTrue(result.getHighlights().isEmpty());
    }

    @Test
    void publicCvReturnsOnlyConsentGrantedMediaWithShortLivedSignedUrls() {
        UUID playerId = UUID.randomUUID();
        UUID cvId = UUID.randomUUID();
        UUID token = UUID.randomUUID();
        String mediaPath = playerId + "/highlight.mp4";
        String thumbnailPath = playerId + "/thumbnail.jpg";
        String rawThumbnail = "https://project.supabase.co/storage/v1/object/private-videos/" + thumbnailPath;
        Player player = new Player();
        player.setId(playerId);
        player.setStatus("ACTIVE");
        PlayerCv cv = PlayerCv.builder().id(cvId).player(player).shareEnabled(true)
                .shareToken(token).publicUpdatedAt(java.time.OffsetDateTime.now()).build();
        MediaAsset publicMedia = MediaAsset.builder().id(UUID.randomUUID()).ownerId(playerId)
                .storageProvider("SUPABASE").storageBucket("private-videos")
                .storagePath(mediaPath).storageUrl("https://project.supabase.co/storage/v1/object/private-videos/" + mediaPath)
                .thumbnailUrl(rawThumbnail).visibility("PUBLIC").build();
        PlayerCvHighlight highlight = PlayerCvHighlight.builder().id(UUID.randomUUID())
                .cv(cv).media(publicMedia).title("Consent granted highlight").build();
        PlayerCvRepository cvs = mock(PlayerCvRepository.class);
        PlayerCvTeamRepository teams = mock(PlayerCvTeamRepository.class);
        PlayerCvHighlightRepository highlights = mock(PlayerCvHighlightRepository.class);
        SupabaseStorageService storage = mock(SupabaseStorageService.class);
        MediaPublicationConsentService consent = mock(MediaPublicationConsentService.class);
        PlayerCvService service = new PlayerCvService();
        service.cvRepository = cvs;
        service.teamRepository = teams;
        service.highlightRepository = highlights;
        service.storageService = storage;
        service.publicationConsentService = consent;
        service.privateVideosBucket = "private-videos";
        service.cvTokenValidityDays = 30;

        when(cvs.findByShareTokenAndEnabled(token)).thenReturn(Optional.of(cv));
        when(teams.findByPlayerIdColumn(playerId)).thenReturn(java.util.List.of());
        when(highlights.findByCvId(cvId)).thenReturn(java.util.List.of(highlight));
        when(consent.hasActiveConsent(publicMedia)).thenReturn(true);
        when(storage.parseStorageObjectLocation(rawThumbnail)).thenReturn(Optional.of(
                new SupabaseStorageService.StorageObjectLocation("private-videos", thumbnailPath)));
        when(storage.createSignedVideoUrl(mediaPath, 60, "private-videos")).thenReturn("https://signed.example/video");
        when(storage.createSignedVideoUrl(thumbnailPath, 60, "private-videos")).thenReturn("https://signed.example/thumbnail");

        PlayerCvDTO result = service.getPublicCv(token);

        assertEquals(1, result.getHighlights().size());
        assertEquals("https://signed.example/video", result.getHighlights().get(0).getStorageUrl());
        assertEquals("https://signed.example/thumbnail", result.getHighlights().get(0).getThumbnailUrl());
        assertFalse(result.getHighlights().get(0).getStorageUrl().contains("/storage/v1/object/"));
        verify(storage).createSignedVideoUrl(mediaPath, 60, "private-videos");
        verify(storage).createSignedVideoUrl(thumbnailPath, 60, "private-videos");
    }

    @Test
    void ownerCvCanReceiveSignedUrlForPrivateHighlight() {
        UUID playerId = UUID.randomUUID();
        UUID cvId = UUID.randomUUID();
        String mediaPath = playerId + "/private.mp4";
        Player player = new Player();
        player.setId(playerId);
        player.setStatus("ACTIVE");
        PlayerCv cv = PlayerCv.builder().id(cvId).player(player).shareEnabled(false).build();
        MediaAsset privateMedia = MediaAsset.builder().id(UUID.randomUUID()).ownerId(playerId)
                .storageProvider("SUPABASE").storageBucket("private-videos")
                .storagePath(mediaPath).storageUrl("https://project.supabase.co/storage/v1/object/private-videos/" + mediaPath)
                .visibility("PRIVATE").build();
        PlayerCvHighlight highlight = PlayerCvHighlight.builder().id(UUID.randomUUID())
                .cv(cv).media(privateMedia).title("Private owner highlight").build();
        PlayerCvRepository cvs = mock(PlayerCvRepository.class);
        PlayerCvTeamRepository teams = mock(PlayerCvTeamRepository.class);
        PlayerCvHighlightRepository highlights = mock(PlayerCvHighlightRepository.class);
        SupabaseStorageService storage = mock(SupabaseStorageService.class);
        PlayerCvService service = new PlayerCvService();
        service.cvRepository = cvs;
        service.teamRepository = teams;
        service.highlightRepository = highlights;
        service.storageService = storage;
        service.privateVideosBucket = "private-videos";

        when(cvs.findByPlayerIdNativeQuery(playerId)).thenReturn(Optional.of(cv));
        when(teams.findByPlayerIdColumn(playerId)).thenReturn(java.util.List.of());
        when(highlights.findByCvId(cvId)).thenReturn(java.util.List.of(highlight));
        when(storage.createSignedVideoUrl(mediaPath, 60, "private-videos")).thenReturn("https://signed.example/private");

        PlayerCvDTO result = service.getCv(playerId, true);

        assertEquals(1, result.getHighlights().size());
        assertEquals("https://signed.example/private", result.getHighlights().get(0).getStorageUrl());
    }

    @Test
    void publicCvShareLinkDoesNotExpireByDefault() {
        UUID playerId = UUID.randomUUID();
        UUID cvId = UUID.randomUUID();
        UUID token = UUID.randomUUID();
        Player player = new Player();
        player.setId(playerId);
        player.setStatus("ACTIVE");
        PlayerCv cv = PlayerCv.builder().id(cvId).player(player).shareEnabled(true)
                .shareToken(token).publicUpdatedAt(java.time.OffsetDateTime.now().minusYears(5)).build();
        PlayerCvRepository cvs = mock(PlayerCvRepository.class);
        PlayerCvTeamRepository teams = mock(PlayerCvTeamRepository.class);
        PlayerCvHighlightRepository highlights = mock(PlayerCvHighlightRepository.class);
        PlayerCvService service = new PlayerCvService();
        service.cvRepository = cvs;
        service.teamRepository = teams;
        service.highlightRepository = highlights;
        service.cvTokenValidityDays = 0;

        when(cvs.findByShareTokenAndEnabled(token)).thenReturn(Optional.of(cv));
        when(teams.findByPlayerIdColumn(playerId)).thenReturn(java.util.List.of());
        when(highlights.findByCvId(cvId)).thenReturn(java.util.List.of());

        PlayerCvDTO result = service.getPublicCv(token);

        assertNotNull(result);
        assertTrue(result.getHighlights().isEmpty());
    }

    @Test
    void publicCvHidesPrivateExternalMediaUntilConsentIsActive() {
        UUID playerId = UUID.randomUUID();
        UUID cvId = UUID.randomUUID();
        UUID token = UUID.randomUUID();
        Player player = activePlayer(playerId);
        MediaAsset privateMedia = MediaAsset.builder()
                .id(UUID.randomUUID())
                .ownerId(playerId)
                .externalUrl("https://video.example.test/highlight")
                .visibility("PRIVATE")
                .build();
        PlayerCvHighlight highlight = PlayerCvHighlight.builder()
                .id(UUID.randomUUID())
                .title("Private highlight")
                .media(privateMedia)
                .build();
        PlayerCv cv = PlayerCv.builder().id(cvId).player(player).shareEnabled(true)
                .shareToken(token).publicUpdatedAt(java.time.OffsetDateTime.now()).build();
        PlayerCvRepository cvs = mock(PlayerCvRepository.class);
        PlayerCvTeamRepository teams = mock(PlayerCvTeamRepository.class);
        PlayerCvHighlightRepository highlights = mock(PlayerCvHighlightRepository.class);
        PlayerCvService service = new PlayerCvService();
        service.cvRepository = cvs;
        service.teamRepository = teams;
        service.highlightRepository = highlights;

        when(cvs.findByShareTokenAndEnabled(token)).thenReturn(Optional.of(cv));
        when(teams.findByPlayerIdColumn(playerId)).thenReturn(java.util.List.of());
        when(highlights.findByCvId(cvId)).thenReturn(java.util.List.of(highlight));

        PlayerCvDTO publicCv = service.getPublicCv(token);

        assertTrue(publicCv.getHighlights().isEmpty());
    }

    @Test
    void publicCvHtmlIncludesPlayerStatsAndEscapesUserProvidedValues() {
        UUID playerId = UUID.randomUUID();
        UUID cvId = UUID.randomUUID();
        UUID token = UUID.randomUUID();
        Player player = activePlayer(playerId);
        player.setDisplayName("MVP <Guard>");
        PlayerCv cv = PlayerCv.builder().id(cvId).player(player).shareEnabled(true)
                .shareToken(token).publicUpdatedAt(java.time.OffsetDateTime.now())
                .stats(java.util.Map.of("Punti", 24, "Nota", "<script>alert(1)</script>"))
                .build();
        PlayerCvRepository cvs = mock(PlayerCvRepository.class);
        PlayerCvTeamRepository teams = mock(PlayerCvTeamRepository.class);
        PlayerCvHighlightRepository highlights = mock(PlayerCvHighlightRepository.class);
        PlayerCvService service = new PlayerCvService();
        service.cvRepository = cvs;
        service.teamRepository = teams;
        service.highlightRepository = highlights;

        when(cvs.findByShareTokenAndEnabled(token)).thenReturn(Optional.of(cv));
        when(teams.findByPlayerIdColumn(playerId)).thenReturn(java.util.List.of());
        when(highlights.findByCvId(cvId)).thenReturn(java.util.List.of());

        String html = service.getPublicCvHtml(token);

        assertTrue(html.contains("MVP &lt;Guard&gt;"));
        assertFalse(html.contains("MVP <Guard>"));
        assertTrue(html.contains("Statistiche"));
        assertTrue(html.contains("Punti"));
        assertTrue(html.contains("24"));
        assertTrue(html.contains("&lt;script&gt;alert(1)&lt;/script&gt;"));
        assertFalse(html.contains("<script>alert(1)</script>"));
    }

    @Test
    void publicCvLinkIsUnavailableWhenPlayerAccountIsSuspended() {
        UUID playerId = UUID.randomUUID();
        UUID token = UUID.randomUUID();
        Player suspended = new Player();
        suspended.setId(playerId);
        suspended.setStatus("SUSPENDED");
        PlayerCv cv = PlayerCv.builder().id(UUID.randomUUID()).player(suspended)
                .shareEnabled(true).shareToken(token)
                .publicUpdatedAt(java.time.OffsetDateTime.now()).build();
        PlayerCvRepository cvs = mock(PlayerCvRepository.class);
        PlayerCvService service = new PlayerCvService();
        service.cvRepository = cvs;
        when(cvs.findByShareTokenAndEnabled(token)).thenReturn(Optional.of(cv));

        assertThrows(jakarta.ws.rs.NotFoundException.class, () -> service.getPublicCv(token));
        verify(cvs).findByShareTokenAndEnabled(token);
    }

    @Test
    void rejectsExpiredPublicCvShareTokens() {
        UUID token = UUID.randomUUID();
        Player active = new Player();
        active.setId(UUID.randomUUID());
        active.setStatus("ACTIVE");
        PlayerCv expired = PlayerCv.builder()
                .id(UUID.randomUUID())
                .player(active)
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

    private static Player activePlayer(UUID playerId) {
        Player player = new Player();
        player.setId(playerId);
        player.setStatus("ACTIVE");
        return player;
    }

    private static void configureShareChangeLock(PlayerCvService service, UUID playerId) {
        EntityManager em = mock(EntityManager.class);
        Query lock = mock(Query.class);
        when(em.createNativeQuery(contains("SELECT id FROM users WHERE id = :playerId AND status = 'ACTIVE' AND deleted_at IS NULL FOR UPDATE")))
                .thenReturn(lock);
        when(lock.setParameter(eq("playerId"), any())).thenReturn(lock);
        when(lock.getSingleResult()).thenReturn(playerId);
        service.entityManager = em;
    }

}
