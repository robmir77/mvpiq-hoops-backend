package com.mvpiq.service.notification;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mvpiq.dto.ai.TrainingGenerationRequestDTO;
import com.mvpiq.model.TrainingProgram;
import com.mvpiq.repositories.NotificationRepository;
import com.mvpiq.repositories.AiTrainingScheduledSessionRepository;
import com.mvpiq.model.AiTrainingScheduledSession;
import com.mvpiq.repositories.TrainingProgramRepository;
import io.quarkus.scheduler.Scheduled;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import lombok.extern.slf4j.Slf4j;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@ApplicationScoped
@Slf4j
public class TrainingReminderScheduler {

    @Inject
    TrainingProgramRepository trainingProgramRepository;

    @Inject
    NotificationRepository notificationRepository;

    @Inject
    AiTrainingScheduledSessionRepository scheduledSessionRepository;

    @Inject
    NotificationService notificationService;

    @Inject
    ObjectMapper objectMapper;

    @Scheduled(
            every = "1m",
            identity = "ai-player-training-reminders",
            concurrentExecution = Scheduled.ConcurrentExecution.SKIP
    )
    @Transactional
    public void dispatchDueTrainingReminders() {
        dispatchDueTrainingRemindersAt(OffsetDateTime.now(ZoneOffset.UTC));
    }

    void dispatchDueTrainingRemindersAt(OffsetDateTime now) {
        boolean sessionTableAvailable = scheduledSessionRepository != null && scheduledSessionRepository.isTableAvailable();
        if (sessionTableAvailable) dispatchDueSessionReminders(now);
        List<TrainingProgram> programs = trainingProgramRepository.findCompletedAiProgramsForReminders();
        Set<UUID> supersededProgramIds = programs.stream()
                .map(TrainingProgram::getParentProgram)
                .filter(parent -> parent != null && parent.getId() != null)
                .map(TrainingProgram::getId)
                .collect(Collectors.toSet());
        for (TrainingProgram program : programs) {
            if (supersededProgramIds.contains(program.getId())) continue;
            try {
                dispatchIfDue(program, now, sessionTableAvailable);
            } catch (Exception e) {
                log.error("Unable to process scheduled training reminder for program {}", program.getId(), e);
            }
        }
    }


    private void dispatchDueSessionReminders(OffsetDateTime now) {
        List<AiTrainingScheduledSession> due = scheduledSessionRepository.findDueBetween(
                now.minusMinutes(5), now.plusNanos(1));
        for (AiTrainingScheduledSession session : due) {
            try {
                TrainingProgram program = session.getTrainingProgram();
                if (program == null || !Boolean.TRUE.equals(program.getIsActive())
                        || program.getOwner() == null || program.getOwner().getId() == null) continue;
                TrainingGenerationRequestDTO parameters = objectMapper.convertValue(
                        program.getAiGenerationParameters(), TrainingGenerationRequestDTO.class);
                String scheduledAt = session.getScheduledAt().toString();
                String key = "ai-session:" + session.getId() + ":" + scheduledAt;
                UUID athleteId = session.getAthlete().getId();
                if (!notificationRepository.tryAcquireTrainingReminderLock(key)) continue;
                if (notificationRepository.existsTrainingReminder(athleteId, key)) continue;
                notificationService.sendScheduledTrainingReminderNotification(
                        athleteId, program.getId(), session.getId(), session.getTitle(),
                        parameters.getSkillFocus(), scheduledAt, key);
            } catch (Exception e) {
                log.error("Unable to dispatch reminder for AI training session {}", session.getId(), e);
            }
        }
    }

    private void dispatchIfDue(TrainingProgram program, OffsetDateTime now, boolean sessionTableAvailable) {
        if (sessionTableAvailable && scheduledSessionRepository.countForProgram(program.getId()) > 0) return;
        if (program.getOwner() == null || program.getOwner().getId() == null || program.getId() == null) return;
        if (program.getAiGenerationParameters() == null) return;

        TrainingGenerationRequestDTO schedule = objectMapper.convertValue(
                program.getAiGenerationParameters(), TrainingGenerationRequestDTO.class);
        if (schedule.getTrainingDaysOfWeek() == null || schedule.getTrainingDaysOfWeek().isEmpty()
                || schedule.getPreferredTrainingTime() == null || schedule.getTimeZoneId() == null
                || schedule.getWeeks() == null || schedule.getWeeks() < 1) return;

        ZoneId zone;
        LocalTime preferredTime;
        try {
            zone = ZoneId.of(schedule.getTimeZoneId());
            preferredTime = LocalTime.parse(schedule.getPreferredTrainingTime());
        } catch (Exception invalidSchedule) {
            log.warn("Skipping invalid training reminder schedule for program {}", program.getId());
            return;
        }

        ZonedDateTime localNow = now.atZoneSameInstant(zone);
        int weekday = localNow.getDayOfWeek().getValue();
        if (!schedule.getTrainingDaysOfWeek().contains(weekday)) return;

        OffsetDateTime programCreated = program.getGeneratedAt() != null
                ? program.getGeneratedAt()
                : program.getCreatedAt();
        if (programCreated == null) return;
        LocalDate programStart = programCreated.atZoneSameInstant(zone).toLocalDate();
        LocalDate today = localNow.toLocalDate();
        if (today.isBefore(programStart) || !today.isBefore(programStart.plusWeeks(schedule.getWeeks()))) return;

        LocalDateTime scheduledLocal = today.atTime(preferredTime);
        ZonedDateTime scheduledZoned = scheduledLocal.atZone(zone);
        Duration delay = Duration.between(scheduledZoned, localNow);
        if (delay.isNegative() || delay.compareTo(Duration.ofMinutes(2)) >= 0) return;

        UUID userId = program.getOwner().getId();
        String scheduledAt = scheduledZoned.toOffsetDateTime().toString();
        String scheduleKey = program.getId() + ":" + scheduledAt;
        if (!notificationRepository.tryAcquireTrainingReminderLock(scheduleKey)) return;
        if (notificationRepository.existsTrainingReminder(userId, scheduleKey)) return;

        notificationService.sendScheduledTrainingReminderNotification(
                userId,
                program.getId(),
                program.getTitle(),
                schedule.getSkillFocus(),
                scheduledAt,
                scheduleKey
        );
    }
}
