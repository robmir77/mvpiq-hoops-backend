package com.mvpiq.service.notification;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mvpiq.dto.ai.TrainingGenerationRequestDTO;
import com.mvpiq.enums.GenerationStatus;
import com.mvpiq.model.TrainingProgram;
import com.mvpiq.model.AiTrainingScheduledSession;
import com.mvpiq.repositories.AiTrainingScheduledSessionRepository;
import com.mvpiq.model.User;
import com.mvpiq.repositories.NotificationRepository;
import com.mvpiq.repositories.TrainingProgramRepository;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import static org.mockito.Mockito.*;

class TrainingReminderSchedulerTest {

    @Test
    void doesNotSendSessionReminderForAnArchivedProgram() {
        UUID userId = UUID.randomUUID();
        UUID programId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        User athlete = User.builder().id(userId).build();
        TrainingProgram archivedProgram = TrainingProgram.builder()
                .id(programId).owner(athlete).title("Versione precedente")
                .generatedByAi(true).isActive(false)
                .generationStatus(GenerationStatus.COMPLETED)
                .aiGenerationParameters(new ObjectMapper().valueToTree(TrainingGenerationRequestDTO.builder()
                        .skillFocus("SHOOTING").timeZoneId("Europe/Rome").build()))
                .build();
        OffsetDateTime dueAt = OffsetDateTime.parse("2026-12-28T17:30:00Z");
        AiTrainingScheduledSession session = AiTrainingScheduledSession.builder()
                .id(sessionId).athlete(athlete).trainingProgram(archivedProgram)
                .title("Sessione archiviata").scheduledAt(dueAt).status("PLANNED").build();

        TrainingProgramRepository programs = mock(TrainingProgramRepository.class);
        NotificationRepository notifications = mock(NotificationRepository.class);
        AiTrainingScheduledSessionRepository scheduled = mock(AiTrainingScheduledSessionRepository.class);
        NotificationService service = mock(NotificationService.class);
        when(scheduled.isTableAvailable()).thenReturn(true);
        when(scheduled.findDueBetween(any(), any())).thenReturn(List.of(session));
        when(programs.findCompletedAiProgramsForReminders()).thenReturn(List.of());

        TrainingReminderScheduler scheduler = new TrainingReminderScheduler();
        scheduler.trainingProgramRepository = programs;
        scheduler.notificationRepository = notifications;
        scheduler.scheduledSessionRepository = scheduled;
        scheduler.notificationService = service;
        scheduler.objectMapper = new ObjectMapper();

        scheduler.dispatchDueTrainingRemindersAt(dueAt);

        verifyNoInteractions(notifications, service);
    }




    @Test
    void sendsSessionSpecificReminderWithStableOccurrenceKey() {
        UUID userId = UUID.randomUUID();
        UUID programId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        User athlete = User.builder().id(userId).build();
        TrainingProgram program = TrainingProgram.builder()
                .id(programId).owner(athlete).title("Percorso tiro")
                .generatedByAi(true).generationStatus(GenerationStatus.COMPLETED)
                .aiGenerationParameters(new ObjectMapper().valueToTree(TrainingGenerationRequestDTO.builder()
                        .skillFocus("SHOOTING").timeZoneId("Europe/Rome").build()))
                .build();
        OffsetDateTime dueAt = OffsetDateTime.parse("2026-12-28T17:30:00Z");
        AiTrainingScheduledSession session = AiTrainingScheduledSession.builder()
                .id(sessionId).athlete(athlete).trainingProgram(program)
                .title("Tiro piazzato").scheduledAt(dueAt).status("PLANNED").build();

        TrainingProgramRepository programs = mock(TrainingProgramRepository.class);
        NotificationRepository notifications = mock(NotificationRepository.class);
        AiTrainingScheduledSessionRepository scheduled = mock(AiTrainingScheduledSessionRepository.class);
        NotificationService service = mock(NotificationService.class);
        when(scheduled.isTableAvailable()).thenReturn(true);
        when(scheduled.findDueBetween(any(), any())).thenReturn(List.of(session));
        when(programs.findCompletedAiProgramsForReminders()).thenReturn(List.of());
        when(notifications.tryAcquireTrainingReminderLock(anyString())).thenReturn(true);
        when(notifications.existsTrainingReminder(eq(userId), anyString())).thenReturn(false);

        TrainingReminderScheduler scheduler = new TrainingReminderScheduler();
        scheduler.trainingProgramRepository = programs;
        scheduler.notificationRepository = notifications;
        scheduler.scheduledSessionRepository = scheduled;
        scheduler.notificationService = service;
        scheduler.objectMapper = new ObjectMapper();

        scheduler.dispatchDueTrainingRemindersAt(dueAt);

        verify(service).sendScheduledTrainingReminderNotification(
                eq(userId), eq(programId), eq(sessionId), eq("Tiro piazzato"),
                eq("SHOOTING"), eq(dueAt.toString()), contains("ai-session:" + sessionId));
        verify(scheduled).findDueBetween(eq(dueAt.minusMinutes(5)), any());
    }

    @Test
    void doesNotSendSessionReminderWhenOccurrenceWasAlreadyNotified() {
        UUID userId = UUID.randomUUID();
        UUID programId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        User athlete = User.builder().id(userId).build();
        TrainingProgram program = TrainingProgram.builder()
                .id(programId).owner(athlete).title("Percorso tiro")
                .generatedByAi(true).generationStatus(GenerationStatus.COMPLETED)
                .aiGenerationParameters(new ObjectMapper().valueToTree(TrainingGenerationRequestDTO.builder().skillFocus("SHOOTING").build()))
                .build();
        OffsetDateTime dueAt = OffsetDateTime.parse("2026-12-28T17:30:00Z");
        AiTrainingScheduledSession session = AiTrainingScheduledSession.builder()
                .id(sessionId).athlete(athlete).trainingProgram(program)
                .title("Tiro piazzato").scheduledAt(dueAt).status("PLANNED").build();
        TrainingProgramRepository programs = mock(TrainingProgramRepository.class);
        NotificationRepository notifications = mock(NotificationRepository.class);
        AiTrainingScheduledSessionRepository scheduled = mock(AiTrainingScheduledSessionRepository.class);
        NotificationService service = mock(NotificationService.class);
        when(scheduled.isTableAvailable()).thenReturn(true);
        when(scheduled.findDueBetween(any(), any())).thenReturn(List.of(session));
        when(programs.findCompletedAiProgramsForReminders()).thenReturn(List.of());
        when(notifications.tryAcquireTrainingReminderLock(anyString())).thenReturn(true);
        when(notifications.existsTrainingReminder(eq(userId), anyString())).thenReturn(true);

        TrainingReminderScheduler scheduler = new TrainingReminderScheduler();
        scheduler.trainingProgramRepository = programs;
        scheduler.notificationRepository = notifications;
        scheduler.scheduledSessionRepository = scheduled;
        scheduler.notificationService = service;
        scheduler.objectMapper = new ObjectMapper();

        scheduler.dispatchDueTrainingRemindersAt(dueAt);

        verify(service, never()).sendScheduledTrainingReminderNotification(
                any(), any(), any(), anyString(), anyString(), anyString(), anyString());
    }

    @Test
    void sendsReminderWhenLocalDayAndTimeMatchTheSavedSchedule() {
        UUID userId = UUID.randomUUID();
        UUID programId = UUID.randomUUID();
        TrainingGenerationRequestDTO schedule = TrainingGenerationRequestDTO.builder()
                .skillFocus("SHOOTING")
                .trainingDaysOfWeek(List.of(1, 3, 5))
                .preferredTrainingTime("18:30")
                .timeZoneId("Europe/Rome")
                .weeks(4)
                .build();
        TrainingProgram program = TrainingProgram.builder()
                .id(programId)
                .owner(User.builder().id(userId).build())
                .title("Percorso tiro")
                .generatedByAi(true)
                .generationStatus(GenerationStatus.COMPLETED)
                .generatedAt(OffsetDateTime.parse("2026-12-26T10:00:00Z"))
                .aiGenerationParameters(new ObjectMapper().valueToTree(schedule))
                .build();

        TrainingProgramRepository programs = mock(TrainingProgramRepository.class);
        NotificationRepository notifications = mock(NotificationRepository.class);
        NotificationService service = mock(NotificationService.class);
        when(programs.findCompletedAiProgramsForReminders()).thenReturn(List.of(program));
        when(notifications.tryAcquireTrainingReminderLock(anyString())).thenReturn(true);
        when(notifications.existsTrainingReminder(eq(userId), anyString())).thenReturn(false);

        TrainingReminderScheduler scheduler = new TrainingReminderScheduler();
        scheduler.trainingProgramRepository = programs;
        scheduler.notificationRepository = notifications;
        scheduler.notificationService = service;
        scheduler.objectMapper = new ObjectMapper();

        scheduler.dispatchDueTrainingRemindersAt(OffsetDateTime.parse("2026-12-28T17:30:30Z"));

        verify(service).sendScheduledTrainingReminderNotification(
                eq(userId), eq(programId), eq("Percorso tiro"), eq("SHOOTING"),
                eq("2026-12-28T18:30+01:00"), anyString());
    }

    @Test
    void doesNotSendReminderOnAnUnselectedWeekday() {
        UUID userId = UUID.randomUUID();
        TrainingGenerationRequestDTO schedule = TrainingGenerationRequestDTO.builder()
                .skillFocus("SHOOTING")
                .trainingDaysOfWeek(List.of(1, 3, 5))
                .preferredTrainingTime("18:30")
                .timeZoneId("Europe/Rome")
                .weeks(4)
                .build();
        TrainingProgram program = TrainingProgram.builder()
                .id(UUID.randomUUID())
                .owner(User.builder().id(userId).build())
                .title("Percorso tiro")
                .generatedByAi(true)
                .generationStatus(GenerationStatus.COMPLETED)
                .generatedAt(OffsetDateTime.parse("2026-12-26T10:00:00Z"))
                .aiGenerationParameters(new ObjectMapper().valueToTree(schedule))
                .build();

        TrainingProgramRepository programs = mock(TrainingProgramRepository.class);
        NotificationRepository notifications = mock(NotificationRepository.class);
        NotificationService service = mock(NotificationService.class);
        when(programs.findCompletedAiProgramsForReminders()).thenReturn(List.of(program));

        TrainingReminderScheduler scheduler = new TrainingReminderScheduler();
        scheduler.trainingProgramRepository = programs;
        scheduler.notificationRepository = notifications;
        scheduler.notificationService = service;
        scheduler.objectMapper = new ObjectMapper();

        scheduler.dispatchDueTrainingRemindersAt(OffsetDateTime.parse("2026-12-29T17:30:30Z"));

        verifyNoInteractions(notifications, service);
    }

    @Test
    void schedulesOnlyTheNewestRegeneratedProgramInAParentChildChain() {
        UUID userId = UUID.randomUUID();
        TrainingProgram oldProgram = TrainingProgram.builder()
                .id(UUID.randomUUID())
                .owner(User.builder().id(userId).build())
                .title("Vecchio programma")
                .generatedByAi(true)
                .generationStatus(GenerationStatus.COMPLETED)
                .generatedAt(OffsetDateTime.parse("2026-12-26T10:00:00Z"))
                .aiGenerationParameters(new ObjectMapper().valueToTree(TrainingGenerationRequestDTO.builder()
                        .skillFocus("SHOOTING")
                        .trainingDaysOfWeek(List.of(1, 3, 5))
                        .preferredTrainingTime("18:30")
                        .timeZoneId("Europe/Rome")
                        .weeks(4)
                        .build()))
                .build();
        TrainingProgram newProgram = TrainingProgram.builder()
                .id(UUID.randomUUID())
                .owner(User.builder().id(userId).build())
                .title("Nuovo programma")
                .generatedByAi(true)
                .generationStatus(GenerationStatus.COMPLETED)
                .generatedAt(OffsetDateTime.parse("2026-12-27T10:00:00Z"))
                .parentProgram(oldProgram)
                .aiGenerationParameters(new ObjectMapper().valueToTree(TrainingGenerationRequestDTO.builder()
                        .skillFocus("SHOOTING")
                        .trainingDaysOfWeek(List.of(1, 3, 5))
                        .preferredTrainingTime("18:30")
                        .timeZoneId("Europe/Rome")
                        .weeks(4)
                        .build()))
                .build();

        TrainingProgramRepository programs = mock(TrainingProgramRepository.class);
        NotificationRepository notifications = mock(NotificationRepository.class);
        NotificationService service = mock(NotificationService.class);
        when(programs.findCompletedAiProgramsForReminders()).thenReturn(List.of(oldProgram, newProgram));
        when(notifications.tryAcquireTrainingReminderLock(anyString())).thenReturn(true);
        when(notifications.existsTrainingReminder(eq(userId), anyString())).thenReturn(false);

        TrainingReminderScheduler scheduler = new TrainingReminderScheduler();
        scheduler.trainingProgramRepository = programs;
        scheduler.notificationRepository = notifications;
        scheduler.notificationService = service;
        scheduler.objectMapper = new ObjectMapper();

        scheduler.dispatchDueTrainingRemindersAt(OffsetDateTime.parse("2026-12-28T17:30:30Z"));

        verify(service, times(1)).sendScheduledTrainingReminderNotification(
                eq(userId), eq(newProgram.getId()), eq("Nuovo programma"), eq("SHOOTING"),
                eq("2026-12-28T18:30+01:00"), anyString());
    }

    @Test
    void doesNotSendDuplicateReminderForTheSameProgramAndOccurrence() {
        UUID userId = UUID.randomUUID();
        TrainingProgram program = TrainingProgram.builder()
                .id(UUID.randomUUID())
                .owner(User.builder().id(userId).build())
                .title("Percorso tiro")
                .generatedByAi(true)
                .generationStatus(GenerationStatus.COMPLETED)
                .generatedAt(OffsetDateTime.parse("2026-12-26T10:00:00Z"))
                .aiGenerationParameters(new ObjectMapper().valueToTree(TrainingGenerationRequestDTO.builder()
                        .skillFocus("SHOOTING")
                        .trainingDaysOfWeek(List.of(1, 3, 5))
                        .preferredTrainingTime("18:30")
                        .timeZoneId("Europe/Rome")
                        .weeks(4)
                        .build()))
                .build();

        TrainingProgramRepository programs = mock(TrainingProgramRepository.class);
        NotificationRepository notifications = mock(NotificationRepository.class);
        NotificationService service = mock(NotificationService.class);
        when(programs.findCompletedAiProgramsForReminders()).thenReturn(List.of(program));
        when(notifications.tryAcquireTrainingReminderLock(anyString())).thenReturn(true);
        when(notifications.existsTrainingReminder(eq(userId), anyString())).thenReturn(true);

        TrainingReminderScheduler scheduler = new TrainingReminderScheduler();
        scheduler.trainingProgramRepository = programs;
        scheduler.notificationRepository = notifications;
        scheduler.notificationService = service;
        scheduler.objectMapper = new ObjectMapper();

        scheduler.dispatchDueTrainingRemindersAt(OffsetDateTime.parse("2026-12-28T17:30:30Z"));

        verify(service, never()).sendScheduledTrainingReminderNotification(
                any(), any(), anyString(), anyString(), anyString(), anyString());
    }
}
