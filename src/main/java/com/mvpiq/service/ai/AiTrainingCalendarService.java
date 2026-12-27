package com.mvpiq.service.ai;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.mvpiq.dto.ai.TrainingGenerationRequestDTO;
import com.mvpiq.dto.ai.AiTrainingSessionUpdateDTO;
import com.mvpiq.dto.ai.TrainingProgramDTO;
import com.mvpiq.model.AiTrainingScheduledSession;
import com.mvpiq.model.TrainingProgram;
import com.mvpiq.repositories.AiTrainingScheduledSessionRepository;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import jakarta.ws.rs.BadRequestException;
import jakarta.ws.rs.NotFoundException;

import java.time.*;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.Set;
import java.util.LinkedHashSet;

@ApplicationScoped
public class AiTrainingCalendarService {
    @Inject AiTrainingScheduledSessionRepository sessions;
    @Inject ObjectMapper objectMapper;

    @Transactional
    public void materialize(TrainingProgram program) {
        if (program == null || !Boolean.TRUE.equals(program.getGeneratedByAi())
                || program.getGenerationStatus() != com.mvpiq.enums.GenerationStatus.COMPLETED
                || program.getOwner() == null || program.getId() == null || program.getProgramJson() == null) return;
        if (sessions.countForProgram(program.getId()) > 0) return;
        TrainingGenerationRequestDTO schedule = objectMapper.convertValue(
                program.getAiGenerationParameters(), TrainingGenerationRequestDTO.class);
        TrainingProgramDTO content = objectMapper.convertValue(program.getProgramJson(), TrainingProgramDTO.class);
        if (schedule.getTrainingDaysOfWeek() == null || schedule.getTrainingDaysOfWeek().isEmpty()
                || schedule.getPreferredTrainingTime() == null || schedule.getTimeZoneId() == null
                || schedule.getWeeks() == null || content.getWeeks() == null) return;
        ZoneId zone;
        LocalTime time;
        try {
            zone = ZoneId.of(schedule.getTimeZoneId());
            time = LocalTime.parse(schedule.getPreferredTrainingTime());
        } catch (Exception e) {
            throw new BadRequestException("Invalid AI training schedule timezone or local time");
        }
        OffsetDateTime generatedAt = program.getGeneratedAt() != null ? program.getGeneratedAt() : OffsetDateTime.now();
        LocalDate generatedDate = generatedAt.atZoneSameInstant(zone).toLocalDate();
        LocalDate monday = generatedDate.with(DayOfWeek.MONDAY);
        int firstWeekday = schedule.getTrainingDaysOfWeek().stream().min(Integer::compareTo).orElse(1);
        if (ZonedDateTime.of(monday.plusDays(firstWeekday - 1L), time, zone).toInstant().isBefore(generatedAt.toInstant())) {
            monday = monday.plusWeeks(1);
        }
        for (int week = 1; week <= Math.min(schedule.getWeeks(), content.getWeeks().size()); week++) {
            TrainingProgramDTO.TrainingWeekDTO weekContent = content.getWeeks().get(week - 1);
            if (weekContent.getDays() == null) continue;
            List<Integer> days = new ArrayList<>(schedule.getTrainingDaysOfWeek());
            days.sort(Comparator.naturalOrder());
            for (int i = 0; i < Math.min(days.size(), weekContent.getDays().size()); i++) {
                int weekday = days.get(i);
                LocalDate date = monday.plusWeeks(week - 1L).plusDays(weekday - 1L);
                ZonedDateTime local = ZonedDateTime.of(date, time, zone);
                TrainingProgramDTO.TrainingDayDTO day = weekContent.getDays().get(i);
                int duration = day.getExercises() == null ? 0 : day.getExercises().stream()
                        .filter(e -> e != null && e.getDurationMinutes() != null)
                        .mapToInt(TrainingProgramDTO.TrainingExerciseDTO::getDurationMinutes).sum();
                sessions.persist(AiTrainingScheduledSession.builder()
                        .trainingProgram(program).athlete(program.getOwner())
                        .weekNumber(week).sessionNumber(i + 1)
                        .title(day.getTitle() == null || day.getTitle().isBlank() ? "Allenamento AI" : day.getTitle())
                        .exercises(objectMapper.valueToTree(day.getExercises() == null ? List.of() : day.getExercises()))
                        .plannedDurationMinutes(duration)
                        .scheduledAt(local.toOffsetDateTime()).originalScheduledAt(local.toOffsetDateTime())
                        .timeZoneId(zone.getId()).status("PLANNED").rescheduleCount(0).build());
            }
        }
        sessions.flush();
    }

    public List<AiTrainingScheduledSession> list(UUID athleteId, OffsetDateTime from, OffsetDateTime to) {
        if (from == null || to == null || !to.isAfter(from) || Duration.between(from, to).toDays() > 93)
            throw new BadRequestException("A valid calendar range up to 93 days is required");
        return sessions.findForAthlete(athleteId, from, to);
    }

    public List<AiTrainingScheduledSession> recentCompletedForAthlete(UUID athleteId) {
        return sessions.findRecentCompletedForAthlete(athleteId, 10);
    }

    @Transactional
    public void cancelPlannedSessionsForOtherPrograms(UUID athleteId, UUID activeProgramId) {
        if (athleteId == null || activeProgramId == null) return;
        sessions.cancelPlannedForOtherPrograms(athleteId, activeProgramId);
    }

    @Transactional
    public AiTrainingScheduledSession reschedule(UUID athleteId, UUID sessionId, OffsetDateTime scheduledAt, String timeZoneId) {
        AiTrainingScheduledSession session = owned(athleteId, sessionId);
        if (!"PLANNED".equals(session.getStatus())) throw new BadRequestException("Only planned sessions can be rescheduled");
        if (scheduledAt == null || !scheduledAt.isAfter(OffsetDateTime.now()))
            throw new BadRequestException("New training time must be in the future");
        ZoneId zone;
        try { zone = ZoneId.of(timeZoneId); } catch (Exception e) { throw new BadRequestException("A valid IANA timezone is required"); }
        session.setScheduledAt(scheduledAt.withOffsetSameInstant(zone.getRules().getOffset(scheduledAt.toInstant())));
        session.setTimeZoneId(zone.getId());
        session.setRescheduleCount(session.getRescheduleCount() + 1);
        return session;
    }

    @Transactional
    public AiTrainingScheduledSession skip(UUID athleteId, UUID sessionId) {
        AiTrainingScheduledSession session = owned(athleteId, sessionId);
        if (!"PLANNED".equals(session.getStatus())) throw new BadRequestException("Only planned sessions can be skipped");
        session.setStatus("SKIPPED");
        return session;
    }

    @Transactional
    public AiTrainingScheduledSession start(UUID athleteId, UUID sessionId) {
        AiTrainingScheduledSession session = owned(athleteId, sessionId);
        if (!"PLANNED".equals(session.getStatus())) throw new BadRequestException("Only planned sessions can be started");
        session.setStatus("IN_PROGRESS");
        session.setStartedAt(OffsetDateTime.now());
        return session;
    }


    @Transactional
    public AiTrainingScheduledSession updateProgress(UUID athleteId, UUID sessionId, List<String> completedExerciseIds) {
        AiTrainingScheduledSession session = owned(athleteId, sessionId);
        if (!"IN_PROGRESS".equals(session.getStatus()))
            throw new BadRequestException("Exercise progress can only be updated during an active session");
        if (completedExerciseIds == null || completedExerciseIds.size() > 100)
            throw new BadRequestException("A valid exercise progress list is required");
        List<TrainingProgramDTO.TrainingExerciseDTO> exercises = objectMapper.convertValue(
                session.getExercises(), new TypeReference<List<TrainingProgramDTO.TrainingExerciseDTO>>() {});
        Set<String> allowed = exercises.stream().filter(e -> e != null && e.getExerciseId() != null)
                .map(TrainingProgramDTO.TrainingExerciseDTO::getExerciseId).collect(java.util.stream.Collectors.toSet());
        LinkedHashSet<String> unique = new LinkedHashSet<>(completedExerciseIds);
        if (unique.stream().anyMatch(id -> id == null || id.isBlank() || id.length() > 100 || !allowed.contains(id)))
            throw new BadRequestException("Exercise progress contains an unknown exercise");
        session.setCompletedExerciseIds(objectMapper.valueToTree(List.copyOf(unique)));
        return session;
    }

    @Transactional
    public AiTrainingScheduledSession complete(UUID athleteId, UUID sessionId, AiTrainingSessionUpdateDTO update) {
        AiTrainingScheduledSession session = owned(athleteId, sessionId);
        if (!"IN_PROGRESS".equals(session.getStatus())) throw new BadRequestException("Only in-progress sessions can be completed");
        if (update == null) throw new BadRequestException("Completion data is required");
        if (update.getActualDurationMinutes() != null && (update.getActualDurationMinutes() < 1 || update.getActualDurationMinutes() > 600))
            throw new BadRequestException("Actual duration must be between 1 and 600 minutes");
        if (update.getPerceivedEffort() != null && (update.getPerceivedEffort() < 1 || update.getPerceivedEffort() > 10))
            throw new BadRequestException("Perceived effort must be between 1 and 10");
        if (update.getAthleteNotes() != null && update.getAthleteNotes().length() > 2000)
            throw new BadRequestException("Notes cannot exceed 2000 characters");
        session.setActualDurationMinutes(update.getActualDurationMinutes());
        session.setPerceivedEffort(update.getPerceivedEffort());
        session.setAthleteNotes(update.getAthleteNotes());
        session.setCompletedAt(OffsetDateTime.now());
        session.setStatus("COMPLETED");
        return session;
    }

    private AiTrainingScheduledSession owned(UUID athleteId, UUID sessionId) {
        return sessions.findOwned(sessionId, athleteId)
                .orElseThrow(() -> new NotFoundException("Training session not found"));
    }
}
