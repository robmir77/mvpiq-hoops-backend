package com.mvpiq.service;

import com.mvpiq.model.ConsentRecord;
import com.mvpiq.model.MediaAsset;
import com.mvpiq.model.Player;
import com.mvpiq.model.User;
import com.mvpiq.repositories.ConsentRecordRepository;
import com.mvpiq.repositories.GuardianRelationshipRepository;
import com.mvpiq.repositories.MediaAssetRepository;
import com.mvpiq.repositories.UserRepository;
import jakarta.ws.rs.ForbiddenException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class MediaPublicationConsentServiceTest {
    private MediaAssetRepository mediaRepository;
    private ConsentRecordRepository consentRepository;
    private GuardianRelationshipRepository guardianRepository;
    private UserRepository userRepository;
    private MediaPublicationConsentService service;

    @BeforeEach
    void setUp() {
        mediaRepository = mock(MediaAssetRepository.class);
        consentRepository = mock(ConsentRecordRepository.class);
        guardianRepository = mock(GuardianRelationshipRepository.class);
        userRepository = mock(UserRepository.class);
        service = new MediaPublicationConsentService();
        service.mediaRepository = mediaRepository;
        service.consentRepository = consentRepository;
        service.guardianRepository = guardianRepository;
        service.userRepository = userRepository;
    }

    @Test
    void adultPlayerCanGrantConsentForOwnedPrivateAsset() {
        UUID ownerId = UUID.randomUUID();
        UUID mediaId = UUID.randomUUID();
        Player owner = activePlayer(ownerId, LocalDate.now().minusYears(25));
        MediaAsset media = privateAsset(mediaId, ownerId);
        when(mediaRepository.findById(mediaId)).thenReturn(media);
        when(userRepository.findById(ownerId)).thenReturn(owner);
        when(consentRepository.findLatestForEvidence(ownerId, "MEDIA_PUBLICATION", "media-asset:" + mediaId))
                .thenReturn(null);

        ConsentRecord result = service.grant(mediaId, ownerId, "media-publication-v1", null);

        assertEquals("MEDIA_PUBLICATION", result.getConsentType());
        assertEquals("GRANTED", result.getStatus());
        assertEquals("media-asset:" + mediaId, result.getEvidenceReference());
        assertEquals("media-publication-v1", result.getPolicyVersion());
        assertSame(owner, result.getSubject());
        assertSame(owner, result.getEventBy());
        verify(consentRepository).persist(result);
    }

    @Test
    void minorCannotGrantPublicationConsentWithoutVerifiedGuardian() {
        UUID ownerId = UUID.randomUUID();
        UUID mediaId = UUID.randomUUID();
        Player minor = activePlayer(ownerId, LocalDate.now().minusYears(16));
        when(mediaRepository.findById(mediaId)).thenReturn(privateAsset(mediaId, ownerId));
        when(userRepository.findById(ownerId)).thenReturn(minor);

        assertThrows(ForbiddenException.class, () -> service.grant(mediaId, ownerId, "media-publication-v1", null));
        verifyNoInteractions(consentRepository);
    }

    @Test
    void ownerCanRevokeConsentAndAssetBecomesPrivate() {
        UUID ownerId = UUID.randomUUID();
        UUID mediaId = UUID.randomUUID();
        Player owner = activePlayer(ownerId, LocalDate.now().minusYears(22));
        MediaAsset media = privateAsset(mediaId, ownerId);
        media.setVisibility("PUBLIC");
        ConsentRecord active = ConsentRecord.builder()
                .subject(owner).consentType("MEDIA_PUBLICATION").policyVersion("media-publication-v1")
                .status("GRANTED").eventBy(owner).source("MOBILE_APP")
                .evidenceReference("media-asset:" + mediaId).build();
        when(mediaRepository.findById(mediaId)).thenReturn(media);
        when(userRepository.findById(ownerId)).thenReturn(owner);
        when(consentRepository.findLatestForEvidence(ownerId, "MEDIA_PUBLICATION", "media-asset:" + mediaId))
                .thenReturn(active);

        ConsentRecord revoked = service.revoke(mediaId, ownerId);

        assertEquals("REVOKED", revoked.getStatus());
        assertEquals("PRIVATE", media.getVisibility());
        verify(consentRepository).persist(revoked);
    }

    @Test
    void revokedConsentIsNotActive() {
        UUID ownerId = UUID.randomUUID();
        UUID mediaId = UUID.randomUUID();
        ConsentRecord revoked = ConsentRecord.builder().status("REVOKED").build();
        when(consentRepository.findLatestForEvidence(ownerId, "MEDIA_PUBLICATION", "media-asset:" + mediaId))
                .thenReturn(revoked);

        assertFalse(service.hasActiveConsent(privateAsset(mediaId, ownerId)));
    }

    private static Player activePlayer(UUID id, LocalDate birthDate) {
        Player player = new Player();
        player.setId(id);
        player.setUsername("test-player");
        player.setEmail("test@example.invalid");
        player.setStatus("ACTIVE");
        player.setBirthDate(birthDate);
        return player;
    }

    private static MediaAsset privateAsset(UUID id, UUID ownerId) {
        return MediaAsset.builder().id(id).ownerId(ownerId).storageProvider("SUPABASE")
                .storageBucket("private-videos").storagePath(ownerId + "/" + id + ".mp4")
                .visibility("PRIVATE").storageUrl("private").build();
    }
}
