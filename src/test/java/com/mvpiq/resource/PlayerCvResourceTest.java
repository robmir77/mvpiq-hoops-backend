package com.mvpiq.resource;

import com.mvpiq.enums.UserRole;
import com.mvpiq.security.RoleBasedSecurityService;
import com.mvpiq.service.PlayerCvService;
import com.mvpiq.service.PdfGenerationService;
import jakarta.ws.rs.ForbiddenException;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

class PlayerCvResourceTest {

    @Test
    void preventsAnotherPlayerFromEditingCv() {
        UUID owner = UUID.randomUUID();
        RoleBasedSecurityService security = mock(RoleBasedSecurityService.class);
        PlayerCvService service = mock(PlayerCvService.class);
        PlayerCvResource resource = new PlayerCvResource();
        resource.securityService = security;
        resource.service = service;

        when(security.isOwner(owner)).thenReturn(false);
        when(security.hasRole(UserRole.ADMIN)).thenReturn(false);

        assertThrows(ForbiddenException.class, () -> resource.update(owner, null));
        verifyNoInteractions(service);
    }

    @Test
    void trainerCanReadOnlyAnExplicitlySharedCv() {
        UUID owner = UUID.randomUUID();
        RoleBasedSecurityService security = mock(RoleBasedSecurityService.class);
        PlayerCvService service = mock(PlayerCvService.class);
        PdfGenerationService pdf = mock(PdfGenerationService.class);
        PlayerCvResource resource = new PlayerCvResource();
        resource.securityService = security;
        resource.service = service;
        resource.pdfService = pdf;

        when(security.isOwner(owner)).thenReturn(false);
        when(security.hasRole(UserRole.ADMIN)).thenReturn(false);
        when(security.hasRole(UserRole.TRAINER)).thenReturn(true);
        when(service.isSharingEnabled(owner)).thenReturn(true);

        resource.get(owner);

        verify(service).getCv(owner, false);
    }

    @Test
    void trainerPdfUsesThePublicSafeHighlightView() {
        UUID owner = UUID.randomUUID();
        RoleBasedSecurityService security = mock(RoleBasedSecurityService.class);
        PlayerCvService service = mock(PlayerCvService.class);
        PdfGenerationService pdf = mock(PdfGenerationService.class);
        PlayerCvResource resource = new PlayerCvResource();
        resource.securityService = security;
        resource.service = service;
        resource.pdfService = pdf;

        when(security.isOwner(owner)).thenReturn(false);
        when(security.hasRole(UserRole.ADMIN)).thenReturn(false);
        when(security.hasRole(UserRole.TRAINER)).thenReturn(true);
        when(service.isSharingEnabled(owner)).thenReturn(true);
        when(pdf.generatePdf(owner, false)).thenReturn(new byte[]{1, 2, 3});

        resource.downloadPdf(owner);

        verify(pdf).generatePdf(owner, false);
    }

    @Test
    void trainerCannotReadAnUnsharedCv() {
        UUID owner = UUID.randomUUID();
        RoleBasedSecurityService security = mock(RoleBasedSecurityService.class);
        PlayerCvService service = mock(PlayerCvService.class);
        PlayerCvResource resource = new PlayerCvResource();
        resource.securityService = security;
        resource.service = service;

        when(security.isOwner(owner)).thenReturn(false);
        when(security.hasRole(UserRole.ADMIN)).thenReturn(false);
        when(security.hasRole(UserRole.TRAINER)).thenReturn(true);
        when(service.isSharingEnabled(owner)).thenReturn(false);

        assertThrows(ForbiddenException.class, () -> resource.get(owner));
        verify(service, never()).getCv(owner, false);
    }
}
