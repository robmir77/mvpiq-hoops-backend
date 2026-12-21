package com.mvpiq.service;

import com.mvpiq.dto.ShotEventRequest;
import com.mvpiq.model.ShotEvent;
import com.mvpiq.model.WorkoutSession;
import com.mvpiq.repositories.ShotEventRepository;
import com.mvpiq.repositories.WorkoutSessionRepository;
import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

class ManualWorkoutServiceTest {

    @Test
    void manualShotWithoutTwoOrThreePointValueIsRejected() {
        UUID sessionId = UUID.randomUUID();
        UUID playerId = UUID.randomUUID();
        WorkoutSession session = WorkoutSession.builder()
                .sessionType(WorkoutSession.SessionType.MANUAL)
                .sessionStatus("ACTIVE")
                .build();
        WorkoutSessionRepository sessions = mock(WorkoutSessionRepository.class);
        ShotEventRepository shots = mock(ShotEventRepository.class);
        when(sessions.findByIdAndPlayer(sessionId, playerId)).thenReturn(Optional.of(session));

        WorkoutService service = new WorkoutService();
        service.workoutSessionRepository = sessions;
        service.shotEventRepository = shots;
        ShotEventRequest request = ShotEventRequest.builder()
                .timestampMs(System.currentTimeMillis())
                .shotResult(ShotEvent.ShotResult.MADE)
                .build();

        assertThrows(IllegalArgumentException.class,
                () -> service.addShotEvent(sessionId, playerId, request));
        verify(shots, never()).persist(any(ShotEvent.class));
    }

    @Test
    void manualShotAcceptsTwoOrThreePointValue() {
        UUID sessionId = UUID.randomUUID();
        UUID playerId = UUID.randomUUID();
        WorkoutSession session = WorkoutSession.builder()
                .sessionType(WorkoutSession.SessionType.MANUAL)
                .sessionStatus("ACTIVE")
                .build();
        WorkoutSessionRepository sessions = mock(WorkoutSessionRepository.class);
        ShotEventRepository shots = mock(ShotEventRepository.class);
        when(sessions.findByIdAndPlayer(sessionId, playerId)).thenReturn(Optional.of(session));
        when(shots.countByWorkoutSession(sessionId)).thenReturn(1L);
        when(shots.countByWorkoutSessionAndResult(sessionId, ShotEvent.ShotResult.MADE)).thenReturn(1L);

        WorkoutService service = new WorkoutService();
        service.workoutSessionRepository = sessions;
        service.shotEventRepository = shots;
        ShotEventRequest request = ShotEventRequest.builder()
                .timestampMs(System.currentTimeMillis())
                .shotResult(ShotEvent.ShotResult.MADE)
                .shotValue(3)
                .build();

        ShotEvent result = service.addShotEvent(sessionId, playerId, request);

        org.junit.jupiter.api.Assertions.assertEquals(3, result.getShotValue());
        verify(shots).persist(any(ShotEvent.class));
        verify(sessions).persist(session);
    }
}
