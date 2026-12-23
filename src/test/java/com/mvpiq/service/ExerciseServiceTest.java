package com.mvpiq.service;

import com.mvpiq.model.Exercise;
import com.mvpiq.model.User;
import com.mvpiq.repositories.ExerciseRepository;
import com.mvpiq.repositories.MediaAssetRepository;
import com.mvpiq.repositories.UserRepository;
import org.junit.jupiter.api.Test;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ExerciseServiceTest {
    @Test
    void newExercisesDefaultToPrivateEvenWhenOwnerProfileIsPublic() {
        UUID ownerId = UUID.randomUUID();
        User owner = User.builder().id(ownerId).publicProfile(true).build();
        ExerciseRepository exercises = mock(ExerciseRepository.class);
        UserRepository users = mock(UserRepository.class);
        when(users.findById(ownerId)).thenReturn(owner);
        ExerciseService service = new ExerciseService();
        service.exerciseRepository = exercises;
        service.userRepository = users;
        service.mediaAssetRepository = mock(MediaAssetRepository.class);

        Exercise input = Exercise.builder().title("Ball handling").build();
        Exercise created = service.createExercise(input, ownerId, null);

        assertEquals("PRIVATE", created.getVisibility());
        verify(exercises).persist(created);
    }

    @Test
    void updatesVisibilityWithoutChangingOwnership() {
        UUID ownerId = UUID.randomUUID();
        UUID exerciseId = UUID.randomUUID();
        User owner = User.builder().id(ownerId).build();
        Exercise existing = Exercise.builder().id(exerciseId).owner(owner).title("Drill").visibility("PRIVATE").build();
        ExerciseRepository exercises = mock(ExerciseRepository.class);
        when(exercises.findById(exerciseId)).thenReturn(existing);
        ExerciseService service = new ExerciseService();
        service.exerciseRepository = exercises;

        Exercise update = Exercise.builder().title("Drill").visibility("PUBLIC").build();
        Exercise result = service.updateExercise(exerciseId, update);

        assertEquals("PUBLIC", result.getVisibility());
        assertSame(owner, result.getOwner());
    }

    @Test
    void rejectsUnknownVisibilityValues() {
        UUID ownerId = UUID.randomUUID();
        User owner = User.builder().id(ownerId).build();
        UserRepository users = mock(UserRepository.class);
        when(users.findById(ownerId)).thenReturn(owner);
        ExerciseService service = new ExerciseService();
        service.userRepository = users;
        service.exerciseRepository = mock(ExerciseRepository.class);
        service.mediaAssetRepository = mock(MediaAssetRepository.class);

        Exercise input = Exercise.builder().title("Drill").visibility("WORLD").build();
        assertThrows(IllegalArgumentException.class, () -> service.createExercise(input, ownerId, null));
    }
}