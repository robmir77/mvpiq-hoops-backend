package com.mvpiq.service;

import com.mvpiq.model.GameMatch;
import com.mvpiq.repositories.GameMatchRepository;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class GameMatchServiceTest {

    @Test
    void listingMatchesPersistsElapsedClockTime() {
        UUID playerId = UUID.randomUUID();
        OffsetDateTime startedAt = OffsetDateTime.now().minusSeconds(10);
        GameMatch match = GameMatch.builder()
                .remainingSeconds(100)
                .clockRunning(true)
                .clockStartedAt(startedAt)
                .build();
        GameMatchRepository repository = mock(GameMatchRepository.class);
        when(repository.findByPlayer(playerId)).thenReturn(List.of(match));

        GameMatchService service = new GameMatchService();
        service.matches = repository;

        List<GameMatch> result = service.list(playerId);

        assertEquals(1, result.size());
        assertTrue(match.getRemainingSeconds() <= 90 && match.getRemainingSeconds() >= 89);
        assertTrue(match.getClockRunning());
        assertNotNull(match.getClockStartedAt());
        assertTrue(match.getClockStartedAt().isAfter(startedAt));
    }

    @Test
    void listingMatchesStopsAnExpiredClock() {
        UUID playerId = UUID.randomUUID();
        GameMatch match = GameMatch.builder()
                .remainingSeconds(5)
                .clockRunning(true)
                .clockStartedAt(OffsetDateTime.now().minusSeconds(10))
                .build();
        GameMatchRepository repository = mock(GameMatchRepository.class);
        when(repository.findByPlayer(playerId)).thenReturn(List.of(match));

        GameMatchService service = new GameMatchService();
        service.matches = repository;

        service.list(playerId);

        assertEquals(0, match.getRemainingSeconds());
        assertFalse(match.getClockRunning());
        assertNull(match.getClockStartedAt());
    }
}
