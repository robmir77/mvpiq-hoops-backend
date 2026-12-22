package com.mvpiq.service;

import com.mvpiq.model.AthleteGoal;
import com.mvpiq.repositories.AthleteGoalsRepository;
import jakarta.ws.rs.NotFoundException;
import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ProgressTrackingServiceTest {
    @Test
    void goalProgressCannotBeReadByAnotherAthlete() {
        UUID owner = UUID.randomUUID();
        UUID other = UUID.randomUUID();
        UUID goalId = UUID.randomUUID();
        AthleteGoalsRepository repository = mock(AthleteGoalsRepository.class);
        ProgressTrackingService service = new ProgressTrackingService();
        service.athleteGoalRepository = repository;
        AthleteGoal goal = mock(AthleteGoal.class);
        when(repository.findByIdOptional(goalId)).thenReturn(Optional.of(goal));
        when(goal.getAthleteId()).thenReturn(owner);

        assertNull(service.getGoalProgress(other, goalId));
    }

    @Test
    void goalProgressCannotBeUpdatedByAnotherAthlete() {
        UUID owner = UUID.randomUUID();
        UUID other = UUID.randomUUID();
        UUID goalId = UUID.randomUUID();
        AthleteGoalsRepository repository = mock(AthleteGoalsRepository.class);
        ProgressTrackingService service = new ProgressTrackingService();
        service.athleteGoalRepository = repository;
        AthleteGoal goal = mock(AthleteGoal.class);
        when(repository.findByIdOptional(goalId)).thenReturn(Optional.of(goal));
        when(goal.getAthleteId()).thenReturn(owner);

        assertThrows(NotFoundException.class, () -> service.updateGoalProgress(other, goalId, 10));
        verify(repository, never()).persist(any(AthleteGoal.class));
    }
}
