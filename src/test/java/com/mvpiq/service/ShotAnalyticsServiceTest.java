package com.mvpiq.service;

import com.mvpiq.exception.ResourceNotFoundException;
import com.mvpiq.model.ShotEvent;
import com.mvpiq.model.WorkoutSession;
import com.mvpiq.repositories.ShotEventRepository;
import com.mvpiq.repositories.WorkoutSessionRepository;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ShotAnalyticsServiceTest {

    @Test
    void hotZonesAreLimitedToTheRequestedSessionAndNewestFirst() {
        UUID sessionId = UUID.randomUUID();
        UUID playerId = UUID.randomUUID();
        WorkoutSession session = WorkoutSession.builder().build();
        WorkoutSessionRepository sessions = mock(WorkoutSessionRepository.class);
        ShotEventRepository shots = mock(ShotEventRepository.class);
        when(sessions.findByIdAndPlayer(sessionId, playerId)).thenReturn(Optional.of(session));
        when(shots.findByWorkoutSession(sessionId)).thenReturn(List.of(
                shot(ShotEvent.ShotResult.MADE, 100L),
                shot(ShotEvent.ShotResult.MISS, 200L),
                shot(ShotEvent.ShotResult.MADE, 300L)
        ));

        ShotAnalyticsService service = service(sessions, shots);
        List<ShotEvent> result = service.getHotZones(sessionId, playerId, 1);

        assertEquals(1, result.size());
        assertEquals(300L, result.get(0).getTimestampMs());
        verify(shots).findByWorkoutSession(sessionId);
        verify(shots, never()).findRecentShotsByPlayer(any(), anyInt());
    }

    @Test
    void coldZonesExcludeMadeShotsAndAreLimitedToSession() {
        UUID sessionId = UUID.randomUUID();
        UUID playerId = UUID.randomUUID();
        WorkoutSessionRepository sessions = mock(WorkoutSessionRepository.class);
        ShotEventRepository shots = mock(ShotEventRepository.class);
        when(sessions.findByIdAndPlayer(sessionId, playerId)).thenReturn(Optional.of(WorkoutSession.builder().build()));
        when(shots.findByWorkoutSession(sessionId)).thenReturn(List.of(
                shot(ShotEvent.ShotResult.MADE, 100L),
                shot(ShotEvent.ShotResult.MISS, 200L),
                shot(ShotEvent.ShotResult.AIRBALL, 300L)
        ));

        List<ShotEvent> result = service(sessions, shots).getColdZones(sessionId, playerId, 1);

        assertEquals(1, result.size());
        assertEquals(ShotEvent.ShotResult.AIRBALL, result.get(0).getShotResult());
        verify(shots).findByWorkoutSession(sessionId);
    }

    @Test
    void analyticsRejectsUnknownOrForeignSession() {
        UUID sessionId = UUID.randomUUID();
        UUID playerId = UUID.randomUUID();
        WorkoutSessionRepository sessions = mock(WorkoutSessionRepository.class);
        ShotEventRepository shots = mock(ShotEventRepository.class);
        when(sessions.findByIdAndPlayer(sessionId, playerId)).thenReturn(Optional.empty());

        assertThrows(ResourceNotFoundException.class,
                () -> service(sessions, shots).getHotZones(sessionId, playerId, 10));

        verifyNoInteractions(shots);
    }

    private static ShotAnalyticsService service(WorkoutSessionRepository sessions, ShotEventRepository shots) {
        ShotAnalyticsService service = new ShotAnalyticsService();
        service.workoutSessionRepository = sessions;
        service.shotEventRepository = shots;
        return service;
    }

    private static ShotEvent shot(ShotEvent.ShotResult result, long timestamp) {
        return ShotEvent.builder().shotResult(result).timestampMs(timestamp).build();
    }
}
