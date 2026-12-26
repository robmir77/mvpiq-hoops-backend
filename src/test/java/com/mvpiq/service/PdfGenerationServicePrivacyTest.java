package com.mvpiq.service;

import com.mvpiq.dto.PlayerCvDTO;
import com.mvpiq.dto.PlayerCvHighlightDTO;
import com.mvpiq.model.Player;
import com.mvpiq.model.PlayerCv;
import com.mvpiq.repositories.PlayerCvRepository;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PdfGenerationServicePrivacyTest {
    @Test
    void publicPdfUsesConsentFilteredHighlightsAndNeverIncludesAccountEmail() {
        UUID token = UUID.randomUUID();
        UUID cvId = UUID.randomUUID();
        Player player = new Player();
        player.setDisplayName("Public Athlete");
        player.setEmail("private-account@example.com");
        PlayerCv cv = PlayerCv.builder().id(cvId).player(player).build();

        PlayerCvHighlightDTO safeHighlight = PlayerCvHighlightDTO.builder()
                .id(UUID.randomUUID())
                .title("Approved highlight")
                .storageUrl("https://signed.example/video")
                .thumbnailUrl("https://signed.example/thumbnail")
                .build();
        PlayerCvDTO safeCv = new PlayerCvDTO();
        safeCv.setHighlights(List.of(safeHighlight));

        PlayerCvService playerCvService = mock(PlayerCvService.class);
        PlayerCvRepository repository = mock(PlayerCvRepository.class);
        playerCvService.cvRepository = repository;
        when(playerCvService.getPublicCv(token)).thenReturn(safeCv);
        when(repository.findByShareToken(token)).thenReturn(Optional.of(cv));

        PdfGenerationService pdfService = new PdfGenerationService();
        pdfService.playerCvService = playerCvService;

        var result = pdfService.buildPublicPdfCvDTO(token);

        assertEquals("", result.getPlayerEmail());
        assertEquals("Public Athlete", result.getPlayerName());
        assertEquals(1, result.getHighlights().size());
        assertEquals("https://signed.example/video", result.getHighlights().get(0).getExternalUrl());
        assertEquals("https://signed.example/thumbnail", result.getHighlights().get(0).getThumbnailUrl());
    }
}
