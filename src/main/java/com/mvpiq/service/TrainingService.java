package com.mvpiq.service;

import com.mvpiq.model.AthletePoints;
import com.mvpiq.dto.TrainingProgramViewDTO;
import com.mvpiq.dto.TrainingProgramAssignmentViewDTO;
import com.mvpiq.model.TrainingProgramAssignment;
import com.mvpiq.model.TrainingAssignmentSession;
import com.mvpiq.repositories.TrainingAssignmentSessionRepository;
import com.mvpiq.repositories.TrainingProgramAssignmentRepository;
import com.mvpiq.repositories.UserRepository;
import com.mvpiq.security.AthleteDataAccessPolicy;
import com.mvpiq.service.notification.NotificationService;
import jakarta.transaction.Transactional;
import java.time.OffsetDateTime;
import java.time.LocalDate;
import java.time.DayOfWeek;
import java.time.ZoneOffset;
import java.time.temporal.TemporalAdjusters;
import com.mvpiq.model.TrainingProgram;
import com.mvpiq.model.TrainingSession;
import com.mvpiq.repositories.AthletePointsRepository;
import com.mvpiq.repositories.TrainingProgramRepository;
import com.mvpiq.repositories.TrainingSessionRepository;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import java.util.*;

@ApplicationScoped
public class TrainingService {

    @Inject
    TrainingProgramRepository programRepository;

    @Inject
    TrainingSessionRepository sessionRepository;

    @Inject
    AthletePointsRepository pointsRepository;

    @Inject
    TrainingProgramAssignmentRepository assignmentRepository;

    @Inject
    TrainingAssignmentSessionRepository assignmentSessionRepository;

    @Inject
    UserRepository userRepository;

    @Inject
    AthleteDataAccessPolicy athleteDataAccessPolicy;

    @Inject
    NotificationService notificationService;

    public List<TrainingProgram> getPublicPrograms() {
        return programRepository.findPublicPrograms();
    }

    public List<TrainingProgramViewDTO> getPublicProgramViews() {
        return programRepository.findPublicPrograms().stream().map(this::toProgramView).toList();
    }

    public List<TrainingProgramViewDTO> getTrainerProgramViews(UUID trainerId) {
        return programRepository.findByOwnerId(trainerId).stream().map(this::toProgramView).toList();
    }

    public TrainingProgramViewDTO toProgramView(TrainingProgram program) {
        List<String> tags = new ArrayList<>();
        if (program.getTags() instanceof Collection<?> values) {
            for (Object value : values) {
                if (value instanceof String tag && !tag.isBlank()) tags.add(tag);
            }
        }
        return TrainingProgramViewDTO.builder()
                .id(program.getId())
                .title(program.getTitle())
                .description(program.getDescription())
                .programJson(program.getProgramJson())
                .isPublic(program.getIsPublic())
                .createdAt(program.getCreatedAt())
                .updatedAt(program.getUpdatedAt())
                .estimatedDurationMinutes(program.getEstimatedDurationMinutes())
                .difficulty(program.getDifficulty())
                .tags(tags)
                .sourceType(program.getSourceType() != null ? program.getSourceType().name() : null)
                .generatedByAi(program.getGeneratedByAi())
                .generationStatus(program.getGenerationStatus() != null ? program.getGenerationStatus().name() : null)
                .publishedAt(program.getPublishedAt())
                .build();
    }

    @Transactional
    public TrainingProgramAssignmentViewDTO assignProgram(UUID trainerId, UUID programId, UUID athleteId,
                                                          OffsetDateTime startsAt, OffsetDateTime targetEndAt, String notes) {
        TrainingProgram program = programRepository.findById(programId);
        if (program == null || program.getOwner() == null || !trainerId.equals(program.getOwner().getId())) {
            throw new IllegalArgumentException("Training program not found");
        }
        if (!athleteDataAccessPolicy.canTrainerAccess(trainerId, athleteId)) {
            throw new SecurityException("An active trainer assignment and current athlete consent are required");
        }
        if (assignmentRepository.existsActive(programId, athleteId)) {
            throw new IllegalStateException("This program is already assigned to the athlete");
        }
        if (startsAt != null && targetEndAt != null && targetEndAt.isBefore(startsAt)) {
            throw new IllegalArgumentException("Target end date cannot be before the start date");
        }
        if (notes != null && notes.length() > 2000) {
            throw new IllegalArgumentException("Assignment notes cannot exceed 2000 characters");
        }
        var trainer = userRepository.findById(trainerId);
        var athlete = userRepository.findById(athleteId);
        if (trainer == null || athlete == null) throw new IllegalArgumentException("Trainer or athlete not found");

        TrainingProgramAssignment assignment = TrainingProgramAssignment.builder()
                .program(program)
                .trainer(trainer)
                .athlete(athlete)
                .status("ASSIGNED")
                .startsAt(startsAt)
                .targetEndAt(targetEndAt)
                .notes(notes == null || notes.isBlank() ? null : notes.trim())
                .createdAt(OffsetDateTime.now())
                .updatedAt(OffsetDateTime.now())
                .build();
        assignmentRepository.persist(assignment);
        notificationService.sendTrainingProgramAssignedNotification(
                athleteId, assignment.getId(), program.getId(), program.getTitle(), trainer.getDisplayName());
        return toAssignmentView(assignment);
    }

    public List<TrainingProgramAssignmentViewDTO> getTrainerAssignments(UUID trainerId) {
        return assignmentRepository.findByTrainer(trainerId).stream()
                .filter(assignment -> athleteDataAccessPolicy.canTrainerAccess(trainerId, assignment.getAthlete().getId()))
                .map(this::toAssignmentView)
                .toList();
    }

    public List<TrainingProgramAssignmentViewDTO> getAthleteAssignments(UUID athleteId) {
        return assignmentRepository.findByAthlete(athleteId).stream().map(this::toAssignmentView).toList();
    }

    @Transactional
    public TrainingProgramAssignmentViewDTO updateAssignmentStatus(UUID currentUserId, boolean isAdmin,
                                                                   UUID assignmentId, String requestedStatus) {
        TrainingProgramAssignment assignment = assignmentRepository.findById(assignmentId);
        if (assignment == null) throw new IllegalArgumentException("Training assignment not found");
        String currentStatus = assignment.getStatus();
        String nextStatus = requestedStatus == null ? "" : requestedStatus.trim().toUpperCase();

        boolean athleteAction = currentUserId.equals(assignment.getAthlete().getId());
        boolean trainerAction = currentUserId.equals(assignment.getTrainer().getId());
        if (!isAdmin && !athleteAction && !trainerAction) throw new SecurityException("You cannot update this assignment");

        if (athleteAction && !isAdmin) {
            if (!List.of("IN_PROGRESS", "COMPLETED").contains(nextStatus)) {
                throw new SecurityException("Athletes can only start or complete an assigned program");
            }
            if (("ASSIGNED".equals(currentStatus) && !"IN_PROGRESS".equals(nextStatus))
                    || ("IN_PROGRESS".equals(currentStatus) && !"COMPLETED".equals(nextStatus))
                    || List.of("COMPLETED", "CANCELLED").contains(currentStatus)) {
                throw new IllegalStateException("Invalid training assignment status transition");
            }
        } else if (trainerAction && !isAdmin) {
            if (!"CANCELLED".equals(nextStatus) || List.of("COMPLETED", "CANCELLED").contains(currentStatus)) {
                throw new SecurityException("Trainers can only cancel an active assignment");
            }
            if (!athleteDataAccessPolicy.canTrainerAccess(assignment.getTrainer().getId(), assignment.getAthlete().getId())) {
                throw new SecurityException("Current athlete consent is required");
            }
        } else if (isAdmin) {
            boolean validAdminTransition = switch (currentStatus) {
                case "ASSIGNED" -> List.of("IN_PROGRESS", "CANCELLED").contains(nextStatus);
                case "IN_PROGRESS" -> List.of("COMPLETED", "CANCELLED").contains(nextStatus);
                case "COMPLETED", "CANCELLED" -> currentStatus.equals(nextStatus);
                default -> false;
            };
            if (!validAdminTransition) throw new IllegalStateException("Invalid training assignment status transition");
        }

        assignment.setStatus(nextStatus);
        assignment.setCompletedAt("COMPLETED".equals(nextStatus) ? OffsetDateTime.now() : null);
        assignment.setUpdatedAt(OffsetDateTime.now());
        return toAssignmentView(assignment);
    }

    private TrainingProgramAssignmentViewDTO toAssignmentView(TrainingProgramAssignment assignment) {
        return TrainingProgramAssignmentViewDTO.builder()
                .id(assignment.getId())
                .status(assignment.getStatus())
                .startsAt(assignment.getStartsAt())
                .targetEndAt(assignment.getTargetEndAt())
                .completedAt(assignment.getCompletedAt())
                .notes(assignment.getNotes())
                .createdAt(assignment.getCreatedAt())
                .trainerId(assignment.getTrainer() != null ? assignment.getTrainer().getId() : null)
                .trainerDisplayName(assignment.getTrainer() != null ? assignment.getTrainer().getDisplayName() : null)
                .athleteId(assignment.getAthlete() != null ? assignment.getAthlete().getId() : null)
                .athleteDisplayName(assignment.getAthlete() != null ? assignment.getAthlete().getDisplayName() : null)
                .program(assignment.getProgram() != null ? toProgramView(assignment.getProgram()) : null)
                .build();
    }

    public List<TrainingSession> getUserSessions(UUID userId) {
        return sessionRepository.findByUser(userId);
    }

    public Map<String, Object> getUserStats(UUID userId) {

        long legacySessions = sessionRepository.countByUser(userId);

        List<TrainingSession> sessionList = sessionRepository.findByUser(userId);
        List<TrainingAssignmentSession> completedProgramSessions = assignmentSessionRepository.findCompletedByAthlete(userId);
        int programSessionMinutes = completedProgramSessions.stream()
                .map(s -> Optional.ofNullable(s.getActualDurationMinutes()).orElse(0))
                .reduce(0, Integer::sum);

        int totalSeconds = sessionList.stream()
                .map(s -> Optional.ofNullable(s.getDurationSeconds()).orElse(0))
                .reduce(0, Integer::sum);

        int minutes = (totalSeconds / 60) + programSessionMinutes;
        long sessions = legacySessions + completedProgramSessions.size();

        Optional<AthletePoints> pointsOpt = pointsRepository.findByPlayer(userId);
        long totalPoints = pointsOpt.map(AthletePoints::getTotalPoints).orElse(0L);

        Map<String, Object> stats = new HashMap<>();
        stats.put("sessions", sessions);
        stats.put("minutes", minutes);
        stats.put("points", totalPoints);
        stats.put("programSessions", completedProgramSessions.size());
        stats.put("programMinutes", programSessionMinutes);
        stats.put("weeklyProgress", buildWeeklyProgress(userId));

        return stats;
    }
    /**
     * Eight ISO weeks (Monday-Sunday) with UTC date boundaries. Adherence
     * compares completed sessions with the week in which they were planned;
     * actual minutes are recorded in the week of completion.
     */
    private List<Map<String, Object>> buildWeeklyProgress(UUID userId) {
        LocalDate currentWeek = LocalDate.now(ZoneOffset.UTC)
                .with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        LocalDate firstWeek = currentWeek.minusWeeks(7);
        OffsetDateTime rangeStart = firstWeek.atStartOfDay().atOffset(ZoneOffset.UTC);
        OffsetDateTime rangeEnd = currentWeek.plusWeeks(1).atStartOfDay().atOffset(ZoneOffset.UTC);

        Map<String, Map<String, Object>> buckets = new LinkedHashMap<>();
        for (int i = 0; i < 8; i++) {
            Map<String, Object> bucket = new LinkedHashMap<>();
            bucket.put("weekStart", firstWeek.plusWeeks(i).toString());
            bucket.put("plannedSessions", 0);
            bucket.put("completedSessions", 0);
            bucket.put("plannedMinutes", 0);
            bucket.put("actualMinutes", 0);
            bucket.put("otherCompletedSessions", 0);
            buckets.put((String) bucket.get("weekStart"), bucket);
        }

        for (TrainingSession session : sessionRepository.findByUserAndSessionDateRange(userId, rangeStart, rangeEnd)) {
            if (session.getSessionDate() == null) continue;
            Map<String, Object> bucket = buckets.get(isoWeekStart(session.getSessionDate()));
            if (bucket == null) continue;
            increment(bucket, "otherCompletedSessions", 1);
            increment(bucket, "actualMinutes", Optional.ofNullable(session.getDurationSeconds()).orElse(0) / 60);
        }

        for (TrainingAssignmentSession session : assignmentSessionRepository.findForAthleteWeeklyProgress(userId, rangeStart, rangeEnd)) {
            if (session.getScheduledAt() != null) {
                Map<String, Object> plannedBucket = buckets.get(isoWeekStart(session.getScheduledAt()));
                if (plannedBucket != null) {
                    increment(plannedBucket, "plannedSessions", 1);
                    increment(plannedBucket, "plannedMinutes", Optional.ofNullable(session.getPlannedDurationMinutes()).orElse(0));
                    if ("COMPLETED".equals(session.getStatus())) increment(plannedBucket, "completedSessions", 1);
                }
            }
            if ("COMPLETED".equals(session.getStatus()) && session.getCompletedAt() != null) {
                Map<String, Object> completedBucket = buckets.get(isoWeekStart(session.getCompletedAt()));
                if (completedBucket != null) {
                    increment(completedBucket, "actualMinutes", Optional.ofNullable(session.getActualDurationMinutes()).orElse(0));
                }
            }
        }
        return new ArrayList<>(buckets.values());
    }

    private String isoWeekStart(OffsetDateTime value) {
        return value.withOffsetSameInstant(ZoneOffset.UTC).toLocalDate()
                .with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).toString();
    }

    private void increment(Map<String, Object> bucket, String key, int amount) {
        int current = ((Number) bucket.get(key)).intValue();
        bucket.put(key, current + amount);
    }

}