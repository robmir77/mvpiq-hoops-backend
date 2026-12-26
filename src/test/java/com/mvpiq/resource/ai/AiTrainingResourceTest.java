package com.mvpiq.resource.ai;

import com.mvpiq.dto.ai.TrainingGenerationRequestDTO;
import com.mvpiq.model.TrainingProgram;
import com.mvpiq.security.RoleBasedSecurityService;
import com.mvpiq.service.ai.AiTrainingService;
import jakarta.ws.rs.BadRequestException;
import jakarta.ws.rs.ForbiddenException;
import jakarta.ws.rs.core.Response;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

class AiTrainingResourceTest {
    @Test
    void personalAiTrainingResourceIsNotAvailableToTrainerRole() {
        jakarta.annotation.security.RolesAllowed roles =
                AiTrainingResource.class.getAnnotation(jakarta.annotation.security.RolesAllowed.class);
        assertNotNull(roles);
        assertArrayEquals(new String[]{"PLAYER", "ADMIN"}, roles.value());
    }


    @Test
    void generationAlwaysUsesTheAuthenticatedPlayerInsteadOfClientAthleteId() {
        UUID current = UUID.randomUUID();
        UUID forged = UUID.randomUUID();
        RoleBasedSecurityService security = mock(RoleBasedSecurityService.class);
        AiTrainingService service = mock(AiTrainingService.class);
        AiTrainingResource resource = new AiTrainingResource();
        resource.securityService = security;
        resource.aiTrainingService = service;
        when(security.getCurrentUserId()).thenReturn(current);
        when(service.hasPublicExercisesForSkillFocus("SHOOTING")).thenReturn(true);

        TrainingGenerationRequestDTO request = TrainingGenerationRequestDTO.builder()
                .athleteId(forged)
                .goal("Improve shooting")
                .skillFocus("SHOOTING")
                .skillLevel("INTERMEDIATE")
                .sessionsPerWeek(3)
                .trainingDaysOfWeek(java.util.List.of(1, 3, 5))
                .preferredTrainingTime("18:30")
                .timeZoneId("Europe/Rome")
                .sessionDurationMinutes(60)
                .weeks(4)
                .build();
        TrainingProgram generated = TrainingProgram.builder().id(UUID.randomUUID()).build();
        when(service.generateTrainingProgram(any())).thenReturn(generated);

        Response response = resource.generateTrainingProgram(request);

        ArgumentCaptor<TrainingGenerationRequestDTO> captor = ArgumentCaptor.forClass(TrainingGenerationRequestDTO.class);
        verify(service).generateTrainingProgram(captor.capture());
        assertEquals(current, captor.getValue().getAthleteId());
        assertEquals(Response.Status.CREATED.getStatusCode(), response.getStatus());
    }

    @Test
    void rejectsGenerationWithoutAnAuthenticatedUser() {
        RoleBasedSecurityService security = mock(RoleBasedSecurityService.class);
        AiTrainingResource resource = new AiTrainingResource();
        resource.securityService = security;
        when(security.getCurrentUserId()).thenReturn(null);

        assertThrows(jakarta.ws.rs.NotAuthorizedException.class,
                () -> resource.generateTrainingProgram(new TrainingGenerationRequestDTO()));
    }

    @Test
    void rejectsProgramsForAnotherAthlete() {
        UUID current = UUID.randomUUID();
        UUID other = UUID.randomUUID();
        RoleBasedSecurityService security = mock(RoleBasedSecurityService.class);
        AiTrainingService service = mock(AiTrainingService.class);
        AiTrainingResource resource = new AiTrainingResource();
        resource.securityService = security;
        resource.aiTrainingService = service;
        when(security.getCurrentUserId()).thenReturn(current);
        when(security.hasRole(com.mvpiq.enums.UserRole.ADMIN)).thenReturn(false);

        assertThrows(ForbiddenException.class, () -> resource.getAthleteTrainingPrograms(other));
        verifyNoInteractions(service);
    }


    @Test
    void rejectsOutOfRangePlayerTrainingParameters() {
        RoleBasedSecurityService security = mock(RoleBasedSecurityService.class);
        AiTrainingService service = mock(AiTrainingService.class);
        AiTrainingResource resource = new AiTrainingResource();
        resource.securityService = security;
        resource.aiTrainingService = service;
        when(security.getCurrentUserId()).thenReturn(UUID.randomUUID());
        when(service.hasPublicExercisesForSkillFocus("SHOOTING")).thenReturn(true);

        TrainingGenerationRequestDTO request = TrainingGenerationRequestDTO.builder()
                .goal("Improve shooting")
                .skillFocus("SHOOTING")
                .skillLevel("INTERMEDIATE")
                .sessionsPerWeek(8)
                .trainingDaysOfWeek(java.util.List.of(1, 3, 5))
                .preferredTrainingTime("18:30")
                .timeZoneId("Europe/Rome")
                .sessionDurationMinutes(60)
                .weeks(4)
                .build();

        assertThrows(BadRequestException.class, () -> resource.generateTrainingProgram(request));
        verifyNoInteractions(service);
    }

    @Test
    void rejectsAdditionalNotesLongerThanFiveHundredCharacters() {
        RoleBasedSecurityService security = mock(RoleBasedSecurityService.class);
        AiTrainingService service = mock(AiTrainingService.class);
        AiTrainingResource resource = new AiTrainingResource();
        resource.securityService = security;
        resource.aiTrainingService = service;
        when(security.getCurrentUserId()).thenReturn(UUID.randomUUID());

        TrainingGenerationRequestDTO request = TrainingGenerationRequestDTO.builder()
                .goal("Improve shooting")
                .skillFocus("SHOOTING")
                .skillLevel("INTERMEDIATE")
                .sessionsPerWeek(3)
                .trainingDaysOfWeek(java.util.List.of(1, 3, 5))
                .preferredTrainingTime("18:30")
                .timeZoneId("Europe/Rome")
                .sessionDurationMinutes(60)
                .weeks(4)
                .additionalNotes("x".repeat(501))
                .build();

        assertThrows(BadRequestException.class, () -> resource.generateTrainingProgram(request));
        verifyNoInteractions(service);
    }

    @Test
    void rejectsSkillFocusWithoutPublicCatalogExercises() {
        RoleBasedSecurityService security = mock(RoleBasedSecurityService.class);
        AiTrainingService service = mock(AiTrainingService.class);
        AiTrainingResource resource = new AiTrainingResource();
        resource.securityService = security;
        resource.aiTrainingService = service;
        when(security.getCurrentUserId()).thenReturn(UUID.randomUUID());
        when(service.hasPublicExercisesForSkillFocus("DRIBBLING")).thenReturn(false);

        TrainingGenerationRequestDTO request = TrainingGenerationRequestDTO.builder()
                .goal("Improve ball handling")
                .skillFocus("DRIBBLING")
                .skillLevel("INTERMEDIATE")
                .sessionsPerWeek(3)
                .trainingDaysOfWeek(java.util.List.of(1, 3, 5))
                .preferredTrainingTime("18:30")
                .timeZoneId("Europe/Rome")
                .sessionDurationMinutes(60)
                .weeks(4)
                .build();

        assertThrows(BadRequestException.class, () -> resource.generateTrainingProgram(request));
        verify(service).hasPublicExercisesForSkillFocus("DRIBBLING");
        verifyNoMoreInteractions(service);
    }

    @Test
    void rejectsDuplicateTrainingDaysForWeeklySchedule() {
        RoleBasedSecurityService security = mock(RoleBasedSecurityService.class);
        AiTrainingService service = mock(AiTrainingService.class);
        AiTrainingResource resource = new AiTrainingResource();
        resource.securityService = security;
        resource.aiTrainingService = service;
        when(security.getCurrentUserId()).thenReturn(UUID.randomUUID());

        TrainingGenerationRequestDTO request = TrainingGenerationRequestDTO.builder()
                .goal("Improve shooting")
                .skillFocus("SHOOTING")
                .skillLevel("INTERMEDIATE")
                .sessionsPerWeek(3)
                .trainingDaysOfWeek(java.util.List.of(1, 1, 3))
                .preferredTrainingTime("18:30")
                .timeZoneId("Europe/Rome")
                .sessionDurationMinutes(60)
                .weeks(4)
                .build();

        assertThrows(BadRequestException.class, () -> resource.generateTrainingProgram(request));
        verifyNoInteractions(service);
    }

    @Test
    void rejectsUnsupportedBasketballSkillFocus() {
        RoleBasedSecurityService security = mock(RoleBasedSecurityService.class);
        AiTrainingService service = mock(AiTrainingService.class);
        AiTrainingResource resource = new AiTrainingResource();
        resource.securityService = security;
        resource.aiTrainingService = service;
        when(security.getCurrentUserId()).thenReturn(UUID.randomUUID());

        TrainingGenerationRequestDTO request = TrainingGenerationRequestDTO.builder()
                .goal("Improve shooting")
                .skillFocus("UNSUPPORTED")
                .skillLevel("INTERMEDIATE")
                .sessionsPerWeek(3)
                .trainingDaysOfWeek(java.util.List.of(1, 3, 5))
                .preferredTrainingTime("18:30")
                .timeZoneId("Europe/Rome")
                .sessionDurationMinutes(60)
                .weeks(4)
                .build();

        assertThrows(BadRequestException.class, () -> resource.generateTrainingProgram(request));
        verifyNoInteractions(service);
    }

    @Test
    void rejectsNullGenerationRequest() {
        RoleBasedSecurityService security = mock(RoleBasedSecurityService.class);
        AiTrainingResource resource = new AiTrainingResource();
        resource.securityService = security;
        when(security.getCurrentUserId()).thenReturn(UUID.randomUUID());

        assertThrows(BadRequestException.class, () -> resource.generateTrainingProgram(null));
    }
}
