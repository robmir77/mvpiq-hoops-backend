package com.mvpiq.resource;

import com.mvpiq.security.RoleBasedSecurityService;
import com.mvpiq.service.MediaService;
import com.mvpiq.service.MediaPublicationConsentService;
import com.mvpiq.model.ConsentRecord;
import jakarta.ws.rs.ForbiddenException;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class MediaResourceTest {

    @Test
    void privateVideoReadUsesAuthenticatedIdentityInsteadOfRequesterId() {
        UUID currentUser = UUID.randomUUID();
        UUID athleteId = UUID.randomUUID();
        RoleBasedSecurityService security = mock(RoleBasedSecurityService.class);
        MediaService service = mock(MediaService.class);
        MediaResource resource = new MediaResource();
        resource.securityService = security;
        resource.mediaService = service;

        when(security.getCurrentUserId()).thenReturn(currentUser);
        when(service.getVideosByAthlete(athleteId, currentUser)).thenReturn(List.of());

        var response = resource.getVideos(athleteId, currentUser);

        assertEquals(200, response.getStatus());
        verify(service).getVideosByAthlete(athleteId, currentUser);
    }

    @Test
    void publicationConsentGrantUsesOnlyAuthenticatedActorIdentity() {
        UUID currentUser = UUID.randomUUID();
        UUID mediaId = UUID.randomUUID();
        UUID guardianRelationshipId = UUID.randomUUID();
        UUID consentId = UUID.randomUUID();
        RoleBasedSecurityService security = mock(RoleBasedSecurityService.class);
        MediaPublicationConsentService consentService = mock(MediaPublicationConsentService.class);
        MediaResource resource = new MediaResource();
        resource.securityService = security;
        resource.publicationConsentService = consentService;
        ConsentRecord consent = mock(ConsentRecord.class);
        when(security.getCurrentUserId()).thenReturn(currentUser);
        when(consentService.grant(mediaId, currentUser, "media-policy-v1", guardianRelationshipId))
                .thenReturn(consent);
        when(consent.getId()).thenReturn(consentId);
        when(consent.getStatus()).thenReturn("GRANTED");
        when(consent.getConsentType()).thenReturn("MEDIA_PUBLICATION");

        var response = resource.grantPublicationConsent(mediaId,
                new MediaResource.MediaPublicationConsentRequest("media-policy-v1", guardianRelationshipId));

        assertEquals(201, response.getStatus());
        verify(consentService).grant(mediaId, currentUser, "media-policy-v1", guardianRelationshipId);
    }

    @Test
    void publicationConsentRevocationUsesOnlyAuthenticatedActorIdentity() {
        UUID currentUser = UUID.randomUUID();
        UUID mediaId = UUID.randomUUID();
        UUID consentId = UUID.randomUUID();
        RoleBasedSecurityService security = mock(RoleBasedSecurityService.class);
        MediaPublicationConsentService consentService = mock(MediaPublicationConsentService.class);
        MediaResource resource = new MediaResource();
        resource.securityService = security;
        resource.publicationConsentService = consentService;
        ConsentRecord consent = mock(ConsentRecord.class);
        when(security.getCurrentUserId()).thenReturn(currentUser);
        when(consentService.revoke(mediaId, currentUser)).thenReturn(consent);
        when(consent.getId()).thenReturn(consentId);
        when(consent.getStatus()).thenReturn("REVOKED");
        when(consent.getConsentType()).thenReturn("MEDIA_PUBLICATION");

        var response = resource.revokePublicationConsent(mediaId);

        assertEquals(200, response.getStatus());
        verify(consentService).revoke(mediaId, currentUser);
    }

    @Test
    void rejectsSpoofedRequesterId() {
        UUID currentUser = UUID.randomUUID();
        UUID otherUser = UUID.randomUUID();
        RoleBasedSecurityService security = mock(RoleBasedSecurityService.class);
        MediaService service = mock(MediaService.class);
        MediaResource resource = new MediaResource();
        resource.securityService = security;
        resource.mediaService = service;

        when(security.getCurrentUserId()).thenReturn(currentUser);

        assertThrows(ForbiddenException.class, () -> resource.getVideos(UUID.randomUUID(), otherUser));
        verifyNoInteractions(service);
    }
}
