package com.mvpiq.service;

import com.mvpiq.dto.MediaAssetDTO;
import com.mvpiq.model.MediaAsset;
import com.mvpiq.model.User;
import com.mvpiq.repositories.MediaAssetRepository;
import com.mvpiq.repositories.UserRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import jakarta.ws.rs.ForbiddenException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class MediaServicePrivacyTest {
    private MediaAssetRepository mediaRepository;
    private SupabaseStorageService storageService;
    private UserRepository userRepository;
    private MediaPublicationConsentService consentService;
    private MediaService service;
    private GuardianConsentService guardianConsentService;
    private StorageDeletionOutboxService outboxService;
    private EntityManager entityManager;
    private Query nativeQuery;

    @BeforeEach
    void setUp() {
        mediaRepository = mock(MediaAssetRepository.class);
        storageService = mock(SupabaseStorageService.class);
        userRepository = mock(UserRepository.class);
        consentService = mock(MediaPublicationConsentService.class);
        guardianConsentService = mock(GuardianConsentService.class);
        outboxService = mock(StorageDeletionOutboxService.class);
        entityManager = mock(EntityManager.class);
        nativeQuery = mock(Query.class);
        when(entityManager.createNativeQuery(anyString())).thenReturn(nativeQuery);
        when(nativeQuery.setParameter(anyString(), any())).thenReturn(nativeQuery);
        when(nativeQuery.getResultList()).thenReturn(List.of());
        service = new MediaService();
        service.mediaRepo = mediaRepository;
        service.storageService = storageService;
        service.userRepository = userRepository;
        service.publicationConsentService = consentService;
        service.guardianConsentService = guardianConsentService;
        service.storageDeletionOutboxService = outboxService;
        service.entityManager = entityManager;
        service.privateVideosBucket = "private-videos";
    }

    @Test
    void publicCatalogueExcludesAssetsWithoutActivePublicationConsent() {
        MediaAsset asset = asset(UUID.randomUUID(), UUID.randomUUID(), "private-videos", "PUBLIC");
        when(mediaRepository.findPublic()).thenReturn(List.of(asset));
        when(consentService.hasActiveConsent(asset)).thenReturn(false);

        assertTrue(service.getPublicVideos().isEmpty());
        verifyNoInteractions(storageService);
    }

    @Test
    void legacyPublicBucketUrlIsNeverReturnedByOwnerApi() {
        UUID ownerId = UUID.randomUUID();
        MediaAsset legacy = asset(UUID.randomUUID(), ownerId, "videos", "PRIVATE");
        User owner = new User();
        owner.setDisplayName("Owner");
        when(mediaRepository.findByOwner(ownerId)).thenReturn(List.of(legacy));
        when(userRepository.findById(ownerId)).thenReturn(owner);

        List<MediaAssetDTO> result = service.getVideosByAthlete(ownerId, ownerId);

        assertEquals(1, result.size());
        assertNull(result.get(0).getStorageUrl());
        assertEquals("PRIVATE", result.get(0).getVisibility());
        verifyNoInteractions(storageService);
    }

    @Test
    void switchingPublicAssetToPrivateAppendsConsentRevocation() {
        UUID ownerId = UUID.randomUUID();
        UUID mediaId = UUID.randomUUID();
        MediaAsset asset = asset(mediaId, ownerId, "private-videos", "PUBLIC");
        when(mediaRepository.findById(mediaId)).thenReturn(asset);
        when(consentService.hasActiveConsent(asset)).thenReturn(true);

        service.updateMedia(ownerId, mediaId, "title", "description", "PRIVATE");

        verify(consentService).revokeIfGranted(mediaId, ownerId);
        org.mockito.InOrder order = inOrder(entityManager, mediaRepository, consentService);
        order.verify(entityManager).createNativeQuery("SELECT id FROM media_assets WHERE id = :mediaId FOR UPDATE");
        order.verify(mediaRepository).findById(mediaId);
        order.verify(consentService).revokeIfGranted(mediaId, ownerId);
        assertEquals("PRIVATE", asset.getVisibility());
    }

    @Test
    void publicVisibilityCannotBeEnabledWithoutAssetConsent() {
        UUID ownerId = UUID.randomUUID();
        UUID mediaId = UUID.randomUUID();
        MediaAsset asset = asset(mediaId, ownerId, "private-videos", "PRIVATE");
        when(mediaRepository.findById(mediaId)).thenReturn(asset);
        when(consentService.hasActiveConsent(asset)).thenReturn(false);

        assertThrows(ForbiddenException.class,
                () -> service.updateMedia(ownerId, mediaId, "title", "description", "PUBLIC"));
        assertEquals("PRIVATE", asset.getVisibility());
    }


    @Test
    void verifiedGuardianCanReviewPrivateAssetMetadataButNeverReceivesPrivateSignedUrl() {
        UUID ownerId = UUID.randomUUID();
        UUID guardianId = UUID.randomUUID();
        MediaAsset privateAsset = asset(UUID.randomUUID(), ownerId, "private-videos", "PRIVATE");
        privateAsset.setThumbnailUrl("https://project.supabase.co/storage/v1/object/private-videos/" + ownerId + "/thumb.jpg");
        when(mediaRepository.findByOwner(ownerId)).thenReturn(List.of(privateAsset));
        when(userRepository.findById(ownerId)).thenReturn(null);

        List<MediaAssetDTO> result = service.getVideosByAthlete(ownerId, guardianId);

        assertEquals(1, result.size());
        assertNull(result.get(0).getStorageUrl());
        assertNull(result.get(0).getThumbnailUrl());
        assertNull(result.get(0).getOwnerId());
        verify(guardianConsentService).requireVerifiedGuardian(ownerId, guardianId);
        verifyNoInteractions(storageService);
    }

    @Test
    void ownerReceivesShortLivedSignedThumbnailInsteadOfRawSupabaseObjectUrl() {
        UUID ownerId = UUID.randomUUID();
        UUID mediaId = UUID.randomUUID();
        String thumbnailUrl = "https://project.supabase.co/storage/v1/object/private-videos/" + ownerId + "/thumb.jpg";
        String thumbnailPath = ownerId + "/thumb.jpg";
        MediaAsset privateAsset = asset(mediaId, ownerId, "private-videos", "PRIVATE");
        privateAsset.setThumbnailUrl(thumbnailUrl);
        User owner = new User();
        owner.setDisplayName("Owner");
        when(mediaRepository.findByOwner(ownerId)).thenReturn(List.of(privateAsset));
        when(userRepository.findById(ownerId)).thenReturn(owner);
        when(storageService.parseStorageObjectLocation(thumbnailUrl))
                .thenReturn(java.util.Optional.of(new SupabaseStorageService.StorageObjectLocation(
                        "private-videos", thumbnailPath)));
        when(storageService.createSignedVideoUrl(privateAsset.getStoragePath(), 60, "private-videos"))
                .thenReturn("https://signed.example/original");
        when(storageService.createSignedVideoUrl(thumbnailPath, 60, "private-videos"))
                .thenReturn("https://signed.example/thumbnail");

        List<MediaAssetDTO> result = service.getVideosByAthlete(ownerId, ownerId);

        assertEquals("https://signed.example/thumbnail", result.get(0).getThumbnailUrl());
        assertFalse(result.get(0).getThumbnailUrl().contains("/storage/v1/object/private-videos/"));
        verify(storageService).createSignedVideoUrl(thumbnailPath, 60, "private-videos");
    }

    @Test
    void deletingVideoRevokesConsentAndEnqueuesStorageDeletionBeforeRemovingMetadata() {
        UUID ownerId = UUID.randomUUID();
        UUID mediaId = UUID.randomUUID();
        String path = ownerId + "/" + mediaId + ".mp4";
        MediaAsset asset = asset(mediaId, ownerId, "private-videos", "PRIVATE");
        when(mediaRepository.findById(mediaId)).thenReturn(asset);

        service.deleteMedia(ownerId, mediaId);

        verify(consentService).revokeIfGranted(mediaId, ownerId);
        verify(outboxService).enqueueMediaDeletion(ownerId, mediaId, "private-videos", path);
        org.mockito.InOrder order = inOrder(entityManager, mediaRepository, consentService, outboxService);
        order.verify(entityManager).createNativeQuery("SELECT id FROM media_assets WHERE id = :mediaId FOR UPDATE");
        order.verify(mediaRepository).findById(mediaId);
        order.verify(consentService).revokeIfGranted(mediaId, ownerId);
        order.verify(outboxService).enqueueMediaDeletion(ownerId, mediaId, "private-videos", path);
        order.verify(mediaRepository).delete(asset);
        verifyNoInteractions(storageService);
    }

    @Test
    void missingMediaRowLockReturnsNotFoundWithoutLoadingOrDeletingAnything() {
        UUID ownerId = UUID.randomUUID();
        UUID mediaId = UUID.randomUUID();
        when(nativeQuery.getSingleResult()).thenThrow(new jakarta.persistence.NoResultException());

        assertThrows(jakarta.ws.rs.NotFoundException.class, () -> service.deleteMedia(ownerId, mediaId));

        verify(mediaRepository, never()).findById(mediaId);
        verify(mediaRepository, never()).delete(any(MediaAsset.class));
        verifyNoInteractions(consentService, outboxService);
    }

    private static MediaAsset asset(UUID id, UUID ownerId, String bucket, String visibility) {
        return MediaAsset.builder().id(id).ownerId(ownerId).title("Video")
                .mediaType("user_upload").storageProvider("SUPABASE").storageBucket(bucket)
                .storagePath(ownerId + "/" + id + ".mp4").storageUrl("https://public.example/video")
                .visibility(visibility).build();
    }
}
