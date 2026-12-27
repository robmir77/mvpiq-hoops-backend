package com.mvpiq.service.ai;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mvpiq.dto.ai.TrainingGenerationRequestDTO;
import com.mvpiq.dto.ai.AiTrainingSessionUpdateDTO;
import com.mvpiq.dto.ai.TrainingProgramDTO;
import com.mvpiq.enums.GenerationStatus;
import com.mvpiq.model.AiTrainingScheduledSession;
import com.mvpiq.model.TrainingProgram;
import com.mvpiq.model.User;
import com.mvpiq.repositories.AiTrainingScheduledSessionRepository;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.*;

class AiTrainingCalendarServiceTest {

    @Test
    void materializesOneOccurrenceForEachWeekAndSelectedTrainingDay() {
        UUID athleteId = UUID.randomUUID();
        TrainingGenerationRequestDTO schedule = TrainingGenerationRequestDTO.builder()
                .skillFocus("SHOOTING")
                .trainingDaysOfWeek(List.of(1, 3))
                .preferredTrainingTime("18:30")
                .timeZoneId("Europe/Rome")
                .weeks(2)
                .build();
        TrainingProgramDTO content = TrainingProgramDTO.builder().weeks(List.of(
                week(1), week(2)
        )).build();
        TrainingProgram program = TrainingProgram.builder()
                .id(UUID.randomUUID())
                .owner(User.builder().id(athleteId).build())
                .generatedByAi(true)
                .generationStatus(GenerationStatus.COMPLETED)
                .generatedAt(OffsetDateTime.parse("2026-12-26T10:00:00Z"))
                .aiGenerationParameters(new ObjectMapper().valueToTree(schedule))
                .programJson(new ObjectMapper().valueToTree(content))
                .build();

        AiTrainingScheduledSessionRepository repository = mock(AiTrainingScheduledSessionRepository.class);
        when(repository.countForProgram(program.getId())).thenReturn(0L);
        AiTrainingCalendarService service = new AiTrainingCalendarService();
        service.sessions = repository;
        service.objectMapper = new ObjectMapper();

        service.materialize(program);

        ArgumentCaptor<AiTrainingScheduledSession> captor = ArgumentCaptor.forClass(AiTrainingScheduledSession.class);
        verify(repository, times(4)).persist(captor.capture());
        verify(repository).flush();
        List<AiTrainingScheduledSession> occurrences = captor.getAllValues();
        assertEquals(4, occurrences.size());
        assertEquals(1, occurrences.get(0).getWeekNumber());
        assertEquals(1, occurrences.get(0).getSessionNumber());
        assertEquals("Europe/Rome", occurrences.get(0).getTimeZoneId());
        assertEquals(2, occurrences.get(2).getWeekNumber());
        assertTrue(occurrences.get(0).getScheduledAt().isBefore(occurrences.get(2).getScheduledAt()));
    }

    @Test
    void doesNotMaterializeDuplicateOccurrencesForSameProgram() {
        TrainingProgram program = TrainingProgram.builder()
                .id(UUID.randomUUID())
                .owner(User.builder().id(UUID.randomUUID()).build())
                .programJson(new ObjectMapper().createObjectNode())
                .generatedByAi(true)
                .generationStatus(GenerationStatus.COMPLETED)
                .build();
        AiTrainingScheduledSessionRepository repository = mock(AiTrainingScheduledSessionRepository.class);
        when(repository.countForProgram(program.getId())).thenReturn(1L);
        AiTrainingCalendarService service = new AiTrainingCalendarService();
        service.sessions = repository;
        service.objectMapper = new ObjectMapper();

        service.materialize(program);

        verify(repository, never()).persist(any(AiTrainingScheduledSession.class));
    }


    @Test
    void allowsOnlyPlannedSessionsToBeSkippedAndStarted() {
        UUID athleteId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        AiTrainingScheduledSession session = AiTrainingScheduledSession.builder()
                .id(sessionId).athlete(User.builder().id(athleteId).build())
                .status("PLANNED").rescheduleCount(0).build();
        AiTrainingScheduledSessionRepository repository = mock(AiTrainingScheduledSessionRepository.class);
        when(repository.findOwned(sessionId, athleteId)).thenReturn(java.util.Optional.of(session));
        AiTrainingCalendarService service = new AiTrainingCalendarService();
        service.sessions = repository;

        assertEquals("SKIPPED", service.skip(athleteId, sessionId).getStatus());
        session.setStatus("PLANNED");
        assertEquals("IN_PROGRESS", service.start(athleteId, sessionId).getStatus());
    }

    @Test
    void reschedulesWithTheOffsetForTheSelectedIanaTimezone() {
        UUID athleteId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        AiTrainingScheduledSession session = AiTrainingScheduledSession.builder()
                .id(sessionId).athlete(User.builder().id(athleteId).build())
                .status("PLANNED").rescheduleCount(0).build();
        AiTrainingScheduledSessionRepository repository = mock(AiTrainingScheduledSessionRepository.class);
        when(repository.findOwned(sessionId, athleteId)).thenReturn(java.util.Optional.of(session));
        AiTrainingCalendarService service = new AiTrainingCalendarService();
        service.sessions = repository;
        OffsetDateTime requested = OffsetDateTime.now().plusDays(3).withOffsetSameInstant(java.time.ZoneOffset.UTC);

        AiTrainingScheduledSession updated = service.reschedule(athleteId, sessionId, requested, "Europe/Rome");

        assertEquals("Europe/Rome", updated.getTimeZoneId());
        assertEquals(1, updated.getRescheduleCount());
        assertEquals(ZoneId.of("Europe/Rome").getRules().getOffset(requested.toInstant()),
                updated.getScheduledAt().getOffset());
    }


    @Test
    void persistsOnlyExerciseIdsBelongingToTheActiveSession() {
        UUID athleteId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        AiTrainingScheduledSession session = AiTrainingScheduledSession.builder()
                .id(sessionId).athlete(User.builder().id(athleteId).build())
                .status("IN_PROGRESS")
                .exercises(new ObjectMapper().valueToTree(List.of(TrainingProgramDTO.TrainingExerciseDTO.builder()
                        .exerciseId("ex-1").name("Tiro").durationMinutes(20).build())))
                .build();
        AiTrainingScheduledSessionRepository repository = mock(AiTrainingScheduledSessionRepository.class);
        when(repository.findOwned(sessionId, athleteId)).thenReturn(java.util.Optional.of(session));
        AiTrainingCalendarService service = new AiTrainingCalendarService();
        service.sessions = repository;
        service.objectMapper = new ObjectMapper();

        AiTrainingScheduledSession updated = service.updateProgress(athleteId, sessionId, List.of("ex-1"));

        assertEquals("[\"ex-1\"]", updated.getCompletedExerciseIds().toString());
        org.junit.jupiter.api.Assertions.assertThrows(jakarta.ws.rs.BadRequestException.class,
                () -> service.updateProgress(athleteId, sessionId, List.of("unknown-exercise")));
    }

    @Test
    void completesAnInProgressSessionWithValidatedFeedback() {
        UUID athleteId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        AiTrainingScheduledSession session = AiTrainingScheduledSession.builder()
                .id(sessionId).athlete(User.builder().id(athleteId).build())
                .status("IN_PROGRESS").build();
        AiTrainingScheduledSessionRepository repository = mock(AiTrainingScheduledSessionRepository.class);
        when(repository.findOwned(sessionId, athleteId)).thenReturn(java.util.Optional.of(session));
        AiTrainingCalendarService service = new AiTrainingCalendarService();
        service.sessions = repository;
        AiTrainingSessionUpdateDTO update = new AiTrainingSessionUpdateDTO();
        update.setActualDurationMinutes(45);
        update.setPerceivedEffort((short) 7);
        update.setAthleteNotes("Buona qualità tecnica");

        AiTrainingScheduledSession completed = service.complete(athleteId, sessionId, update);

        assertEquals("COMPLETED", completed.getStatus());
        assertEquals(45, completed.getActualDurationMinutes());
        assertEquals(Short.valueOf((short) 7), completed.getPerceivedEffort());
        assertEquals("Buona qualità tecnica", completed.getAthleteNotes());
    }

    @Test
    void delegatesCancellationOfOnlyPlannedSessionsFromPreviousPrograms() {
        UUID athleteId = UUID.randomUUID();
        UUID activeProgramId = UUID.randomUUID();
        AiTrainingScheduledSessionRepository repository = mock(AiTrainingScheduledSessionRepository.class);
        when(repository.cancelPlannedForOtherPrograms(athleteId, activeProgramId)).thenReturn(3L);
        AiTrainingCalendarService service = new AiTrainingCalendarService();
        service.sessions = repository;

        service.cancelPlannedSessionsForOtherPrograms(athleteId, activeProgramId);

        verify(repository).cancelPlannedForOtherPrograms(athleteId, activeProgramId);
    }

    private TrainingProgramDTO.TrainingWeekDTO week(int number) {
        return TrainingProgramDTO.TrainingWeekDTO.builder()
                .week(number)
                .days(List.of(
                        TrainingProgramDTO.TrainingDayDTO.builder().day(1).title("Tiro A")
                                .exercises(List.of(TrainingProgramDTO.TrainingExerciseDTO.builder()
                                        .exerciseId("ex-1").name("Form shooting").durationMinutes(20).build())).build(),
                        TrainingProgramDTO.TrainingDayDTO.builder().day(2).title("Tiro B")
                                .exercises(List.of(TrainingProgramDTO.TrainingExerciseDTO.builder()
                                        .exerciseId("ex-2").name("Catch and shoot").durationMinutes(25).build())).build()
                )).build();
    }
}
