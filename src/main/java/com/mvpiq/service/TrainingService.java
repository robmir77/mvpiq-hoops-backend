package com.mvpiq.service;

import com.mvpiq.model.AthletePoints;
import com.mvpiq.dto.TrainingProgramViewDTO;
import com.mvpiq.dto.TrainingProgramAssignmentViewDTO;
import com.mvpiq.dto.TrainingProgramInterestRequestViewDTO;
import com.mvpiq.model.TrainingProgramInterestRequest;
import com.mvpiq.repositories.TrainingProgramInterestRequestRepository;
import com.mvpiq.repositories.UserRoleRepository;
import com.mvpiq.model.TrainingProgramAssignment;
import com.mvpiq.model.TrainingAssignmentSession;
import com.mvpiq.repositories.TrainingAssignmentSessionRepository;
import com.mvpiq.repositories.TrainingProgramAssignmentRepository;
import com.mvpiq.repositories.UserRepository;
import com.mvpiq.repositories.TrainerProfileRepository;
import com.mvpiq.security.AthleteDataAccessPolicy;
import com.mvpiq.service.notification.NotificationService;
import jakarta.transaction.Transactional;
import java.time.OffsetDateTime;
import java.time.LocalDate;
import java.time.DayOfWeek;
import java.time.ZoneOffset;
import java.time.temporal.TemporalAdjusters;
import com.mvpiq.model.TrainingProgram;
import com.mvpiq.model.User;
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
    TrainingProgramInterestRequestRepository interestRequestRepository;

    @Inject
    UserRoleRepository userRoleRepository;

    @Inject
    TrainingAssignmentSessionRepository assignmentSessionRepository;

    @Inject
    UserRepository userRepository;

    @Inject
    TrainerProfileRepository trainerProfileRepository;

    @Inject
    AthleteDataAccessPolicy athleteDataAccessPolicy;

    @Inject
    NotificationService notificationService;

    public List<TrainingProgram> getPublicPrograms() {
        Set<UUID> publicTrainerIds = publicTrainerIds();
        return programRepository.findPublicPrograms().stream()
                .filter(program -> program.getOwner() != null && publicTrainerIds.contains(program.getOwner().getId()))
                .toList();
    }

    public List<TrainingProgramViewDTO> getPublicProgramViews() {
        return getPublicPrograms().stream().map(this::toProgramView).toList();
    }

    private Set<UUID> publicTrainerIds() {
        return trainerProfileRepository.find(
                        "visibility = 'PUBLIC' and user.deletedAt is null and user.status = 'ACTIVE' "
                                + "and user.id in (select assignment.user.id from UserRoleAssignment assignment "
                                + "where assignment.role.code = 'TRAINER')")
                .list().stream()
                .map(profile -> profile.getUser().getId())
                .collect(java.util.stream.Collectors.toSet());
    }

    public List<TrainingProgramViewDTO> getTrainerProgramViews(UUID trainerId) {
        return programRepository.findByOwnerId(trainerId).stream().map(this::toProgramView).toList();
    }

    /** Public programs are exposed only while their Trainer owner remains active and public. */
    public List<TrainingProgramViewDTO> getPublicProgramsByTrainer(UUID trainerId) {
        User trainer = userRepository.findById(trainerId);
        boolean isTrainer = userRoleRepository.findByUserId(trainerId).stream()
                .anyMatch(role -> role.getRole() != null && "TRAINER".equals(role.getRole().getCode()));
        if (trainer == null || trainer.getDeletedAt() != null || !"ACTIVE".equals(trainer.getStatus())
                || !hasPublicTrainerProfile(trainerId) || !isTrainer) {
            throw new jakarta.ws.rs.NotFoundException("Public trainer profile not found");
        }
        return programRepository.find("owner.id = ?1 and isPublic = true order by publishedAt desc, createdAt desc", trainerId)
                .stream().map(this::toProgramView).toList();
    }

    private boolean hasPublicTrainerProfile(UUID trainerId) {
        return trainerProfileRepository.count(
                "user.id = ?1 and visibility = 'PUBLIC' and user.deletedAt is null and user.status = 'ACTIVE'",
                trainerId) > 0;
    }

    @Transactional
    public TrainingProgramInterestRequestViewDTO requestProgramInterest(UUID athleteId, UUID programId, String message) {
        TrainingProgram program = programRepository.findById(programId);
        if (program == null || !Boolean.TRUE.equals(program.getIsPublic()) || program.getOwner() == null) {
            throw new jakarta.ws.rs.NotFoundException("Public training program not found");
        }
        User trainer = program.getOwner();
        boolean trainerRole = userRoleRepository.findByUserId(trainer.getId()).stream()
                .anyMatch(role -> role.getRole() != null && "TRAINER".equals(role.getRole().getCode()));
        if (trainer.getDeletedAt() != null || !"ACTIVE".equals(trainer.getStatus())
                || !hasPublicTrainerProfile(trainer.getId()) || !trainerRole) {
            throw new jakarta.ws.rs.NotFoundException("Public trainer profile not found");
        }
        User athlete = userRepository.findById(athleteId);
        boolean playerRole = userRoleRepository.findByUserId(athleteId).stream()
                .anyMatch(role -> role.getRole() != null && "PLAYER".equals(role.getRole().getCode()));
        if (athlete == null || athlete.getDeletedAt() != null || !"ACTIVE".equals(athlete.getStatus()) || !playerRole) {
            throw new jakarta.ws.rs.ForbiddenException("Active player account required");
        }
        if (athleteId.equals(trainer.getId())) {
            throw new jakarta.ws.rs.BadRequestException("You cannot request your own program");
        }
        String cleanMessage = message == null || message.isBlank() ? null : message.trim();
        if (cleanMessage != null && cleanMessage.length() > 1000) {
            throw new jakarta.ws.rs.BadRequestException("Message cannot exceed 1000 characters");
        }

        TrainingProgramInterestRequest previous = interestRequestRepository.findLatestByProgramAndAthlete(programId, athleteId);
        if (previous != null && "PENDING".equals(previous.getStatus())) {
            return toInterestRequestView(previous);
        }
        if (previous != null && "ACCEPTED".equals(previous.getStatus())) {
            throw new jakarta.ws.rs.ClientErrorException("This request has already been accepted", jakarta.ws.rs.core.Response.Status.CONFLICT);
        }

        OffsetDateTime now = OffsetDateTime.now();
        TrainingProgramInterestRequest request = TrainingProgramInterestRequest.builder()
                .program(program)
                .trainer(trainer)
                .athlete(athlete)
                .message(cleanMessage)
                .status("PENDING")
                .createdAt(now)
                .updatedAt(now)
                .build();
        interestRequestRepository.persist(request);
        notificationService.sendTrainingProgramInterestRequestedNotification(
                trainer.getId(), request.getId(), program.getId(), program.getTitle(), athlete.getDisplayName());
        return toInterestRequestView(request);
    }

    @Transactional
    public List<TrainingProgramInterestRequestViewDTO> getMyProgramInterestRequests(UUID athleteId) {
        return interestRequestRepository.findByAthlete(athleteId).stream().map(this::toInterestRequestView).toList();
    }

    public List<TrainingProgramInterestRequestViewDTO> getTrainerProgramInterestRequests(UUID trainerId) {
        return interestRequestRepository.findByTrainer(trainerId).stream().map(this::toInterestRequestView).toList();
    }

    @Transactional
    public TrainingProgramInterestRequestViewDTO respondToProgramInterestRequest(UUID trainerId, UUID requestId, String requestedStatus) {
        TrainingProgramInterestRequest request = interestRequestRepository.findById(requestId);
        if (request == null) throw new jakarta.ws.rs.NotFoundException("Program interest request not found");
        if (request.getTrainer() == null || !trainerId.equals(request.getTrainer().getId())) {
            throw new jakarta.ws.rs.NotFoundException("Program interest request not found");
        }
        String nextStatus = requestedStatus == null ? "" : requestedStatus.trim().toUpperCase(Locale.ROOT);
        if (!List.of("ACCEPTED", "DECLINED").contains(nextStatus)) {
            throw new jakarta.ws.rs.BadRequestException("Status must be ACCEPTED or DECLINED");
        }
        if (!"PENDING".equals(request.getStatus())) {
            throw new jakarta.ws.rs.ClientErrorException("Only pending requests can be answered", jakarta.ws.rs.core.Response.Status.CONFLICT);
        }
        request.setStatus(nextStatus);
        request.setRespondedAt(OffsetDateTime.now());
        request.setUpdatedAt(OffsetDateTime.now());
        notificationService.sendTrainingProgramInterestRespondedNotification(
                request.getAthlete().getId(), request.getId(), request.getProgram().getId(),
                request.getProgram().getTitle(), nextStatus);
        return toInterestRequestView(request);
    }

    @Transactional
    public void withdrawProgramInterestRequest(UUID athleteId, UUID requestId) {
        TrainingProgramInterestRequest request = interestRequestRepository.findById(requestId);
        if (request == null || request.getAthlete() == null || !athleteId.equals(request.getAthlete().getId())) {
            throw new jakarta.ws.rs.NotFoundException("Program interest request not found");
        }
        if (!"PENDING".equals(request.getStatus())) {
            throw new jakarta.ws.rs.ClientErrorException("Only pending requests can be withdrawn", jakarta.ws.rs.core.Response.Status.CONFLICT);
        }
        request.setStatus("WITHDRAWN");
        request.setUpdatedAt(OffsetDateTime.now());
        request.setRespondedAt(OffsetDateTime.now());
    }

    private TrainingProgramInterestRequestViewDTO toInterestRequestView(TrainingProgramInterestRequest request) {
        return TrainingProgramInterestRequestViewDTO.builder()
                .id(request.getId())
                .programId(request.getProgram() != null ? request.getProgram().getId() : null)
                .programTitle(request.getProgram() != null ? request.getProgram().getTitle() : null)
                .trainerId(request.getTrainer() != null ? request.getTrainer().getId() : null)
                .trainerDisplayName(request.getTrainer() != null ? request.getTrainer().getDisplayName() : null)
                .athleteId(request.getAthlete() != null ? request.getAthlete().getId() : null)
                .athleteDisplayName(request.getAthlete() != null ? request.getAthlete().getDisplayName() : null)
                .message(request.getMessage())
                .status(request.getStatus())
                .createdAt(request.getCreatedAt())
                .respondedAt(request.getRespondedAt())
                .build();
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