package com.mvpiq.resource;

import com.mvpiq.enums.UserRole;
import com.mvpiq.model.Exercise;
import com.mvpiq.model.User;
import com.mvpiq.security.RoleBasedSecurityService;
import com.mvpiq.service.ExerciseService;
import jakarta.ws.rs.ForbiddenException;
import jakarta.ws.rs.NotFoundException;
import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

class ExerciseResourceTest {
    @Test
    void trainerCannotCreateExerciseForAnotherOwner() {
        UUID current = UUID.randomUUID();
        UUID other = UUID.randomUUID();
        RoleBasedSecurityService security = mock(RoleBasedSecurityService.class);
        ExerciseService service = mock(ExerciseService.class);
        ExerciseResource resource = new ExerciseResource();
        resource.securityService = security;
        resource.exerciseService = service;
        when(security.getCurrentUserId()).thenReturn(current);
        when(security.hasRole(UserRole.ADMIN)).thenReturn(false);

        assertThrows(ForbiddenException.class, () -> resource.createExercise(new Exercise(), other, null));
        verifyNoInteractions(service);
    }

    @Test
    void trainerCannotUpdateAnotherOwnersExercise() {
        UUID current = UUID.randomUUID();
        UUID other = UUID.randomUUID();
        UUID exerciseId = UUID.randomUUID();
        User owner = new User();
        owner.setId(other);
        Exercise exercise = new Exercise();
        exercise.setOwner(owner);
        RoleBasedSecurityService security = mock(RoleBasedSecurityService.class);
        ExerciseService service = mock(ExerciseService.class);
        ExerciseResource resource = new ExerciseResource();
        resource.securityService = security;
        resource.exerciseService = service;
        when(service.getExercise(exerciseId)).thenReturn(Optional.of(exercise));
        when(security.isOwner(other)).thenReturn(false);
        when(security.hasRole(UserRole.ADMIN)).thenReturn(false);

        assertThrows(NotFoundException.class, () -> resource.updateExercise(exerciseId, new Exercise()));
        verify(service, never()).updateExercise(any(), any());
    }
    @Test
    void publicSystemCatalogExerciseCanBeReadWithoutAnOwner() {
        UUID exerciseId = UUID.randomUUID();
        Exercise systemExercise = Exercise.builder()
                .id(exerciseId)
                .title("Stationary Pound Dribble")
                .visibility("PUBLIC")
                .build();
        ExerciseService service = mock(ExerciseService.class);
        ExerciseResource resource = new ExerciseResource();
        resource.exerciseService = service;
        resource.securityService = mock(RoleBasedSecurityService.class);
        when(service.getExercise(exerciseId)).thenReturn(Optional.of(systemExercise));

        var response = resource.getExercise(exerciseId);

        org.junit.jupiter.api.Assertions.assertEquals(200, response.getStatus());
        verify(service).getExercise(exerciseId);
    }

    @Test
    void trainerCannotUpdateOwnerIndependentSystemCatalogExercise() {
        UUID exerciseId = UUID.randomUUID();
        Exercise systemExercise = Exercise.builder().id(exerciseId).visibility("PUBLIC").build();
        ExerciseService service = mock(ExerciseService.class);
        ExerciseResource resource = new ExerciseResource();
        resource.exerciseService = service;
        when(service.getExercise(exerciseId)).thenReturn(Optional.of(systemExercise));

        assertThrows(NotFoundException.class, () -> resource.updateExercise(exerciseId, new Exercise()));
        verify(service, never()).updateExercise(any(), any());
    }

    @Test
    void trainerCannotDeleteOwnerIndependentSystemCatalogExercise() {
        UUID exerciseId = UUID.randomUUID();
        Exercise systemExercise = Exercise.builder().id(exerciseId).visibility("PUBLIC").build();
        ExerciseService service = mock(ExerciseService.class);
        ExerciseResource resource = new ExerciseResource();
        resource.exerciseService = service;
        when(service.getExercise(exerciseId)).thenReturn(Optional.of(systemExercise));

        assertThrows(NotFoundException.class, () -> resource.deleteExercise(exerciseId));
        verify(service, never()).deleteExercise(any());
    }

}
