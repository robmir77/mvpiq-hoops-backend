package com.mvpiq.service;

import com.mvpiq.model.ConsentRecord;
import com.mvpiq.model.AthleteProfile;
import com.mvpiq.model.GuardianRelationship;
import com.mvpiq.model.MediaAsset;
import com.mvpiq.model.Player;
import com.mvpiq.model.User;
import com.mvpiq.repositories.ConsentRecordRepository;
import com.mvpiq.repositories.GuardianRelationshipRepository;
import com.mvpiq.repositories.MediaAssetRepository;
import com.mvpiq.repositories.UserRepository;
import jakarta.ws.rs.ForbiddenException;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class MediaPublicationConsentServiceTest {
    private EntityManager entityManager;
    private MediaAssetRepository mediaRepository;
    private ConsentRecordRepository consentRepository;
    private GuardianRelationshipRepository guardianRepository;
    private UserRepository userRepository;
    private MediaPublicationConsentService service;

    @BeforeEach
    void setUp() {
        entityManager = mock(EntityManager.class);
        Query lockQuery = mock(Query.class);
        when(entityManager.createNativeQuery(contains("SELECT id FROM media_assets WHERE id = :mediaId FOR UPDATE")))
                .thenReturn(lockQuery);
        when(lockQuery.setParameter(eq("mediaId"), any())).thenReturn(lockQuery);
        when(lockQuery.getSingleResult()).thenReturn(UUID.randomUUID());
        mediaRepository = mock(MediaAssetRepository.class);
        consentRepository = mock(ConsentRecordRepository.class);
        guardianRepository = mock(GuardianRelationshipRepository.class);
        userRepository = mock(UserRepository.class);
        service = new MediaPublicationConsentService();
        service.entityManager = entityManager;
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
        assertEquals("PUBLIC", media.getVisibility());
        verify(consentRepository).persist(result);
    }

    @Test
    void grantLocksMediaBeforeReadingExistingConsentLedger() {
        UUID ownerId = UUID.randomUUID();
        UUID mediaId = UUID.randomUUID();
        Player owner = activePlayer(ownerId, LocalDate.now().minusYears(25));
        when(mediaRepository.findById(mediaId)).thenReturn(privateAsset(mediaId, ownerId));
        when(userRepository.findById(ownerId)).thenReturn(owner);
        when(consentRepository.findLatestForEvidence(ownerId, "MEDIA_PUBLICATION", "media-asset:" + mediaId))
                .thenReturn(null);

        service.grant(mediaId, ownerId, "media-publication-v1", null);

        org.mockito.InOrder order = inOrder(entityManager, mediaRepository, consentRepository);
        order.verify(entityManager).createNativeQuery(contains("SELECT id FROM media_assets WHERE id = :mediaId FOR UPDATE"));
        order.verify(mediaRepository).findById(mediaId);
        order.verify(consentRepository).findLatestForEvidence(ownerId, "MEDIA_PUBLICATION", "media-asset:" + mediaId);
        order.verify(consentRepository).persist(any(ConsentRecord.class));
    }

    @Test
    void verifiedGuardianCanGrantPublicationConsentForMinorAsset() {
        UUID ownerId = UUID.randomUUID();
        UUID guardianId = UUID.randomUUID();
        UUID adminId = UUID.randomUUID();
        UUID mediaId = UUID.randomUUID();
        UUID relationshipId = UUID.randomUUID();
        Player minor = activePlayer(ownerId, LocalDate.now().minusYears(16));
        User guardian = activeUser(guardianId);
        User admin = activeUser(adminId);
        AthleteProfile athleteProfile = AthleteProfile.builder().userId(ownerId).user(minor).build();
        var now = java.time.OffsetDateTime.now();
        GuardianRelationship relationship = GuardianRelationship.builder()
                .id(relationshipId).athlete(athleteProfile).guardian(guardian).status("VERIFIED")
                .requestedBy(guardian).acceptedBy(minor).acceptedAt(now)
                .verifiedBy(admin).verifiedAt(now).build();
        MediaAsset media = privateAsset(mediaId, ownerId);
        when(mediaRepository.findById(mediaId)).thenReturn(media);
        when(userRepository.findById(ownerId)).thenReturn(minor);
        when(userRepository.findById(guardianId)).thenReturn(guardian);
        when(guardianRepository.findById(relationshipId)).thenReturn(relationship);
        when(consentRepository.findLatestForEvidence(ownerId, "MEDIA_PUBLICATION", "media-asset:" + mediaId))
                .thenReturn(null);

        ConsentRecord result = service.grant(mediaId, guardianId, "media-publication-v1", relationshipId);

        assertEquals("GRANTED", result.getStatus());
        assertSame(guardian, result.getEventBy());
        assertSame(relationship, result.getGuardianRelationship());
        assertEquals("PUBLIC", media.getVisibility());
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
        org.mockito.InOrder order = inOrder(entityManager, mediaRepository, consentRepository);
        order.verify(entityManager).createNativeQuery(contains("SELECT id FROM media_assets WHERE id = :mediaId FOR UPDATE"));
        order.verify(mediaRepository).findById(mediaId);
        order.verify(consentRepository).findLatestForEvidence(ownerId, "MEDIA_PUBLICATION", "media-asset:" + mediaId);
        order.verify(consentRepository).persist(revoked);
    }

    @Test
    void minorPublicationConsentStopsBeingActiveWhenGuardianRelationshipIsRevoked() {
        UUID ownerId = UUID.randomUUID();
        UUID guardianId = UUID.randomUUID();
        UUID adminId = UUID.randomUUID();
        UUID mediaId = UUID.randomUUID();
        UUID relationshipId = UUID.randomUUID();
        Player minor = activePlayer(ownerId, LocalDate.now().minusYears(16));
        User guardian = activeUser(guardianId);
        User admin = activeUser(adminId);
        AthleteProfile profile = AthleteProfile.builder().userId(ownerId).user(minor).build();
        var now = java.time.OffsetDateTime.now();
        GuardianRelationship relationship = GuardianRelationship.builder()
                .id(relationshipId).athlete(profile).guardian(guardian).status("VERIFIED")
                .requestedBy(guardian).acceptedBy(minor).acceptedAt(now)
                .verifiedBy(admin).verifiedAt(now).build();
        ConsentRecord consent = ConsentRecord.builder()
                .subject(minor).consentType("MEDIA_PUBLICATION").policyVersion("media-publication-v1")
                .status("GRANTED").eventBy(guardian).guardianRelationship(relationship)
                .source("MOBILE_APP").evidenceReference("media-asset:" + mediaId).build();
        when(consentRepository.findLatestForEvidence(ownerId, "MEDIA_PUBLICATION", "media-asset:" + mediaId))
                .thenReturn(consent);

        assertTrue(service.hasActiveConsent(privateAsset(mediaId, ownerId)));
        relationship.setStatus("REVOKED");
        assertFalse(service.hasActiveConsent(privateAsset(mediaId, ownerId)));
    }

    @Test
    void deletionCanAppendRevocationEvenAfterGuardianRelationshipIsNoLongerActive() {
        UUID ownerId = UUID.randomUUID();
        UUID guardianId = UUID.randomUUID();
        UUID mediaId = UUID.randomUUID();
        Player owner = activePlayer(ownerId, LocalDate.now().minusYears(16));
        User guardian = activeUser(guardianId);
        GuardianRelationship revokedRelationship = GuardianRelationship.builder()
                .guardian(guardian).status("REVOKED").build();
        MediaAsset media = privateAsset(mediaId, ownerId);
        ConsentRecord latest = ConsentRecord.builder()
                .subject(owner).consentType("MEDIA_PUBLICATION").policyVersion("media-publication-v1.0")
                .status("GRANTED").eventBy(guardian).guardianRelationship(revokedRelationship)
                .source("MOBILE_APP").evidenceReference("media-asset:" + mediaId).build();
        when(mediaRepository.findById(mediaId)).thenReturn(media);
        when(userRepository.findById(ownerId)).thenReturn(owner);
        when(userRepository.findById(guardianId)).thenReturn(guardian);
        when(consentRepository.findLatestForEvidence(ownerId, "MEDIA_PUBLICATION", "media-asset:" + mediaId))
                .thenReturn(latest);

        service.revokeIfGranted(mediaId, ownerId);

        org.mockito.ArgumentCaptor<ConsentRecord> eventCaptor =
                org.mockito.ArgumentCaptor.forClass(ConsentRecord.class);
        verify(consentRepository).persist(eventCaptor.capture());
        ConsentRecord revocation = eventCaptor.getValue();
        assertEquals("REVOKED", revocation.getStatus());
        assertEquals(ownerId, revocation.getEventBy().getId());
        assertEquals("media-asset:" + mediaId, revocation.getEvidenceReference());
        assertEquals("PRIVATE", media.getVisibility());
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

    private static User activeUser(UUID id) {
        User user = new User();
        user.setId(id);
        user.setUsername("test-" + id.toString().substring(0, 8));
        user.setEmail(id + "@example.invalid");
        user.setStatus("ACTIVE");
        return user;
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
