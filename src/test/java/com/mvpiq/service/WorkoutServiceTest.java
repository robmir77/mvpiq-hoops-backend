package com.mvpiq.service;

import com.mvpiq.exception.ResourceNotFoundException;
import com.mvpiq.model.ShotEvent;
import com.mvpiq.model.WorkoutSession;
import com.mvpiq.repositories.ShotEventRepository;
import com.mvpiq.repositories.WorkoutSessionRepository;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Isolated unit tests for workout session state transitions.
 * No Quarkus runtime, database, or external service is started.
 */
class WorkoutServiceTest {

    @Test
    void pauseActiveSessionChangesStatusAndPersists() {
        UUID sessionId = UUID.randomUUID();
        UUID playerId = UUID.randomUUID();
        WorkoutSession session = session("ACTIVE");
        WorkoutSessionRepository repository = mock(WorkoutSessionRepository.class);
        when(repository.findByIdAndPlayer(sessionId, playerId)).thenReturn(Optional.of(session));

        service(repository).pauseSession(sessionId, playerId);

        assertEquals("PAUSED", session.getSessionStatus());
        verify(repository).persist(session);
    }

    @Test
    void pauseCompletedSessionIsRejectedWithoutPersistence() {
        UUID sessionId = UUID.randomUUID();
        UUID playerId = UUID.randomUUID();
        WorkoutSession session = session("COMPLETED");
        WorkoutSessionRepository repository = mock(WorkoutSessionRepository.class);
        when(repository.findByIdAndPlayer(sessionId, playerId)).thenReturn(Optional.of(session));

        assertThrows(IllegalStateException.class,
                () -> service(repository).pauseSession(sessionId, playerId));

        assertEquals("COMPLETED", session.getSessionStatus());
        verify(repository, never()).persist(any(WorkoutSession.class));
    }

    @Test
    void resumePausedSessionChangesStatusAndPersists() {
        UUID sessionId = UUID.randomUUID();
        UUID playerId = UUID.randomUUID();
        WorkoutSession session = session("PAUSED");
        WorkoutSessionRepository repository = mock(WorkoutSessionRepository.class);
        when(repository.findByIdAndPlayer(sessionId, playerId)).thenReturn(Optional.of(session));

        service(repository).resumeSession(sessionId, playerId);

        assertEquals("ACTIVE", session.getSessionStatus());
        verify(repository).persist(session);
    }

    @Test
    void resumeActiveSessionIsRejectedWithoutPersistence() {
        UUID sessionId = UUID.randomUUID();
        UUID playerId = UUID.randomUUID();
        WorkoutSession session = session("ACTIVE");
        WorkoutSessionRepository repository = mock(WorkoutSessionRepository.class);
        when(repository.findByIdAndPlayer(sessionId, playerId)).thenReturn(Optional.of(session));

        assertThrows(IllegalStateException.class,
                () -> service(repository).resumeSession(sessionId, playerId));

        assertEquals("ACTIVE", session.getSessionStatus());
        verify(repository, never()).persist(any(WorkoutSession.class));
    }

    @Test
    void endActiveSessionMarksItCompletedAndPersists() {
        UUID sessionId = UUID.randomUUID();
        UUID playerId = UUID.randomUUID();
        WorkoutSession session = session("ACTIVE");
        WorkoutSessionRepository repository = mock(WorkoutSessionRepository.class);
        when(repository.findByIdAndPlayer(sessionId, playerId)).thenReturn(Optional.of(session));

        WorkoutSession result = service(repository).endWorkoutSession(sessionId, playerId);

        assertEquals("COMPLETED", result.getSessionStatus());
        assertNotNull(result.getEndTime());
        verify(repository).persist(session);
    }

    @Test
    void endMissingSessionReturnsNotFoundWithoutPersistence() {
        UUID sessionId = UUID.randomUUID();
        UUID playerId = UUID.randomUUID();
        WorkoutSessionRepository repository = mock(WorkoutSessionRepository.class);
        when(repository.findByIdAndPlayer(sessionId, playerId)).thenReturn(Optional.empty());

        assertThrows(ResourceNotFoundException.class,
                () -> service(repository).endWorkoutSession(sessionId, playerId));

        verify(repository, never()).persist(any(WorkoutSession.class));
    }


    @Test
    void realtimeStatsCalculatesShotMetricsAndHeatZones() {
        UUID sessionId = UUID.randomUUID();
        UUID playerId = UUID.randomUUID();
        OffsetDateTime end = OffsetDateTime.parse("2026-12-21T12:00:00Z");
        WorkoutSession session = WorkoutSession.builder()
                .startTime(end.minusSeconds(120))
                .endTime(end)
                .build();
        WorkoutSessionRepository sessionRepository = mock(WorkoutSessionRepository.class);
        ShotEventRepository shotRepository = mock(ShotEventRepository.class);
        when(sessionRepository.findByIdAndPlayer(sessionId, playerId)).thenReturn(Optional.of(session));
        when(shotRepository.findByWorkoutSession(sessionId)).thenReturn(List.of(
                shot(ShotEvent.ShotResult.MADE, 3.0, 40.0, 10.0, 100L),
                shot(ShotEvent.ShotResult.MISS, 5.0, 50.0, 20.0, 200L),
                shot(ShotEvent.ShotResult.MADE, 7.5, null, 30.0, 300L),
                shot(ShotEvent.ShotResult.MADE, 9.0, 60.0, 40.0, 400L)
        ));

        var stats = service(sessionRepository, shotRepository).getRealtimeStats(sessionId, playerId);

        assertEquals(4, stats.getShotCount());
        assertEquals(new java.math.BigDecimal("75.00"), stats.getFieldGoalPercentage());
        assertEquals(2, stats.getShotStreak());
        assertEquals(new java.math.BigDecimal("50.00"), stats.getReleaseAngleAvg());
        assertEquals(new java.math.BigDecimal("25.00"), stats.getReleaseVelocityAvg());
        assertEquals(1, stats.getHeatZones().get("PAINT"));
        assertEquals(1, stats.getHeatZones().get("MID_RANGE"));
        assertEquals(1, stats.getHeatZones().get("CORNER_3"));
        assertEquals(1, stats.getHeatZones().get("TOP_3"));
        assertEquals(120L, stats.getSessionDuration());
        assertEquals(4, stats.getRecentShots().size());
    }

    @Test
    void realtimeStatsHandlesSessionWithoutShotsOrStartTime() {
        UUID sessionId = UUID.randomUUID();
        UUID playerId = UUID.randomUUID();
        WorkoutSession session = WorkoutSession.builder().build();
        WorkoutSessionRepository sessionRepository = mock(WorkoutSessionRepository.class);
        ShotEventRepository shotRepository = mock(ShotEventRepository.class);
        when(sessionRepository.findByIdAndPlayer(sessionId, playerId)).thenReturn(Optional.of(session));
        when(shotRepository.findByWorkoutSession(sessionId)).thenReturn(List.of());

        var stats = service(sessionRepository, shotRepository).getRealtimeStats(sessionId, playerId);

        assertEquals(0, stats.getShotCount());
        assertEquals(0, stats.getFieldGoalPercentage().compareTo(java.math.BigDecimal.ZERO));
        assertEquals(0, stats.getShotStreak());
        assertEquals(0, stats.getReleaseAngleAvg().compareTo(java.math.BigDecimal.ZERO));
        assertEquals(0, stats.getReleaseVelocityAvg().compareTo(java.math.BigDecimal.ZERO));
        assertEquals(0L, stats.getSessionDuration());
        assertTrue(stats.getRecentShots().isEmpty());
    }

    private static ShotEvent shot(ShotEvent.ShotResult result, double distance,
                                  Double releaseAngle, double releaseVelocity, long timestamp) {
        return ShotEvent.builder()
                .shotResult(result)
                .distanceFromHoop(distance)
                .releaseAngle(releaseAngle)
                .releaseVelocity(releaseVelocity)
                .timestampMs(timestamp)
                .courtX(1.0)
                .courtY(2.0)
                .build();
    }

    private static WorkoutSession session(String status) {
        return WorkoutSession.builder().sessionStatus(status).build();
    }

    private static WorkoutService service(WorkoutSessionRepository repository) {
        return service(repository, mock(ShotEventRepository.class));
    }

    private static WorkoutService service(WorkoutSessionRepository sessionRepository,
                                          ShotEventRepository shotRepository) {
        WorkoutService service = new WorkoutService();
        service.workoutSessionRepository = sessionRepository;
        service.shotEventRepository = shotRepository;
        return service;
    }
}
