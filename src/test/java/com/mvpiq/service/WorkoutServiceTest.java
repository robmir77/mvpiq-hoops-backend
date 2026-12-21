package com.mvpiq.service;

import com.mvpiq.exception.ResourceNotFoundException;
import com.mvpiq.model.WorkoutSession;
import com.mvpiq.repositories.WorkoutSessionRepository;
import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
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

    private static WorkoutSession session(String status) {
        return WorkoutSession.builder().sessionStatus(status).build();
    }

    private static WorkoutService service(WorkoutSessionRepository repository) {
        WorkoutService service = new WorkoutService();
        service.workoutSessionRepository = repository;
        return service;
    }
}
