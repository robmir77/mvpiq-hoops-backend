package com.mvpiq.service;

import com.mvpiq.model.*;
import com.mvpiq.repositories.*;
import com.mvpiq.security.AthleteDataAccessPolicy;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import lombok.extern.slf4j.Slf4j;

import java.time.OffsetDateTime;
import java.util.*;

@Slf4j
@ApplicationScoped
public class TrainerService {

    @Inject
    TrainerFollowRepository trainerFollowRepository;

    @Inject
    TrainerAthleteAssignmentRepository assignmentRepository;

    @Inject
    AthleteDataAccessPolicy athleteDataAccessPolicy;

    @Inject
    UserRepository userRepository;

    @Inject
    TrainerProfileRepository trainerProfileRepository;

    @Inject
    UserRoleRepository userRoleRepository;

    @Inject
    TrainerFeedbackRepository trainerFeedbackRepository;

    @Inject
    PlayerRepository playerRepository;

    @Inject
    AthleteGoalRepository athleteGoalRepository;

    @Inject
    WorkoutSessionRepository workoutSessionRepository;

    @Inject
    ProgressTrackingService progressTrackingService;

    /** Public trainer directory: only profiles explicitly published by their owner. */
    @Transactional
    public List<Map<String, Object>> searchPublicTrainers(String query) {
        String normalized = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        if (normalized.length() > 80) {
            throw new jakarta.ws.rs.BadRequestException("Search query is too long");
        }

        List<TrainerProfile> candidates = trainerProfileRepository.find(
                "visibility = 'PUBLIC' and user.deletedAt is null and user.status = 'ACTIVE' "
                        + "and user.id in (select assignment.user.id from UserRoleAssignment assignment "
                        + "where assignment.role.code = 'TRAINER')")
                .page(0, 100).list();

        return candidates.stream()
                .filter(profile -> normalized.isEmpty()
                        || contains(profile.getUser().getDisplayName(), normalized)
                        || contains(profile.getHeadline(), normalized)
                        || contains(profile.getBio(), normalized)
                        || contains(profile.getMethodology(), normalized))
                .limit(50)
                .map(this::toPublicTrainerProfile)
                .toList();
    }

    /** Re-checks the role-specific visibility setting before returning trainer details. */
    @Transactional
    public Optional<Map<String, Object>> getPublicTrainerProfile(UUID trainerId) {
        return trainerProfileRepository.find(
                        "user.id = ?1 and visibility = 'PUBLIC' and user.deletedAt is null and user.status = 'ACTIVE' "
                                + "and user.id in (select assignment.user.id from UserRoleAssignment assignment "
                                + "where assignment.role.code = 'TRAINER')",
                        trainerId)
                .firstResultOptional()
                .map(this::toPublicTrainerProfile);
    }

    private boolean contains(String value, String normalized) {
        return value != null && value.toLowerCase(Locale.ROOT).contains(normalized);
    }

    private Map<String, Object> toPublicTrainerProfile(TrainerProfile profile) {
        Map<String, Object> dto = new LinkedHashMap<>();
        dto.put("id", profile.getUser().getId());
        dto.put("userId", profile.getUser().getId());
        dto.put("displayName", profile.getUser().getDisplayName() == null
                || profile.getUser().getDisplayName().isBlank()
                ? "Trainer" : profile.getUser().getDisplayName().trim());
        dto.put("avatarUrl", profile.getUser().getAvatarUrl());
        dto.put("headline", profile.getHeadline());
        dto.put("bio", profile.getBio());
        dto.put("experienceYears", profile.getExperienceYears());
        dto.put("specializations", profile.getSpecializations() == null ? List.of() : profile.getSpecializations());
        dto.put("certificationSummary", profile.getCertificationSummary());
        dto.put("methodology", profile.getMethodology());
        return dto;
    }

    @Transactional
    public TrainerFollows followPlayer(UUID trainerId, UUID playerId) {
        log.info("Trainer {} following player {}", trainerId, playerId);
        
        // Check if trainer exists and has trainer role
        User trainer = userRepository.findById(trainerId);
        if (trainer == null || trainer.getDeletedAt() != null || !"ACTIVE".equals(trainer.getStatus())) {
            throw new jakarta.ws.rs.NotFoundException("Trainer not found");
        }
        
        // Check if user has trainer role using RBAC
        boolean hasTrainerRole = userRoleRepository.findByUserId(trainerId).stream()
                .anyMatch(ur -> "TRAINER".equals(ur.getRole().getCode()));
        
        if (!hasTrainerRole) {
            throw new jakarta.ws.rs.ForbiddenException("Trainer role required");
        }
        
        // A social follow is available only for player profiles explicitly made public.
        User player = userRepository.findById(playerId);
        if (!(player instanceof Player athlete)
                || athlete.getDeletedAt() != null
                || !"ACTIVE".equals(athlete.getStatus())
                || !Boolean.TRUE.equals(athlete.getPublicProfile())) {
            throw new jakarta.ws.rs.NotFoundException("Public player profile not found");
        }

        // Make retries idempotent (e.g. a mobile client retry after a timeout).
        TrainerFollows existingFollow = trainerFollowRepository.findByTrainerAndPlayer(trainerId, playerId);
        if (existingFollow != null) {
            return existingFollow;
        }
        
        TrainerFollows follow = new TrainerFollows();
        follow.setTrainer(trainer);
        follow.setPlayer(player);
        follow.setCreatedAt(OffsetDateTime.now());
        
        trainerFollowRepository.persist(follow);
        log.info("Trainer {} now following player {}", trainerId, playerId);
        return follow;
    }

    @Transactional
    public void unfollowPlayer(UUID trainerId, UUID playerId) {
        log.info("Trainer {} unfollowing player {}", trainerId, playerId);
        
        TrainerFollows follow = trainerFollowRepository.findByTrainerAndPlayer(trainerId, playerId);
        if (follow != null) {
            trainerFollowRepository.delete(follow);
            log.info("Trainer {} unfollowed player {}", trainerId, playerId);
        }
    }

    public List<TrainerFollows> getTrainerFollows(UUID trainerId) {
        return trainerFollowRepository.findByTrainerId(trainerId);
    }

    public List<TrainerFollows> getPlayerFollowers(UUID playerId) {
        return trainerFollowRepository.findByPlayerId(playerId);
    }

    public boolean isFollowingPlayer(UUID trainerId, UUID playerId) {
        return trainerFollowRepository.existsByTrainerAndPlayer(trainerId, playerId);
    }

    public long getTrainerFollowCount(UUID trainerId) {
        return trainerFollowRepository.countByTrainerId(trainerId);
    }

    public long getPlayerFollowerCount(UUID playerId) {
        return trainerFollowRepository.countByPlayerId(playerId);
    }

    /**
     * Get trainer's players with their progress data
     */
    public List<Map<String, Object>> getTrainerPlayersProgress(UUID trainerId) {
        log.info("Getting progress for trainer's players: {}", trainerId);
        
        List<TrainerAthleteAssignment> assignments = assignmentRepository.findActiveByTrainerId(trainerId);
        List<Map<String, Object>> progressList = new ArrayList<>();

        for (TrainerAthleteAssignment assignment : assignments) {
            UUID athleteId = assignment.getAthlete().getUserId();
            if (!athleteDataAccessPolicy.canTrainerAccess(trainerId, athleteId)) {
                continue;
            }
            Player player = playerRepository.findById(athleteId);
            if (player == null) {
                continue;
            }
            ProgressTrackingService.ProgressSummary summary = progressTrackingService.getProgressSummary(athleteId);
            
            Map<String, Object> playerProgress = new HashMap<>();
            playerProgress.put("playerId", athleteId);
            playerProgress.put("displayName", player.getDisplayName());
            playerProgress.put("avatarUrl", player.getAvatarUrl());
            playerProgress.put("totalSessions", summary.getTotalSessions());
            playerProgress.put("completedGoals", summary.getCompletedGoals());
            playerProgress.put("activeGoals", summary.getActiveGoals());
            playerProgress.put("totalPoints", summary.getTotalPoints());
            playerProgress.put("currentStreak", summary.getCurrentStreak());
            playerProgress.put("weeklySessions", summary.getWeeklySessions());
            playerProgress.put("weeklyMinutes", summary.getWeeklyMinutes());
            
            progressList.add(playerProgress);
        }
        
        return progressList;
    }

    /**
     * Get detailed player information for trainer
     */
    public Optional<Map<String, Object>> getPlayerDetailsForTrainer(UUID trainerId, UUID playerId) {
        log.info("Getting player {} details for trainer {}", playerId, trainerId);
        
        // Verify trainer follows this player
        if (!athleteDataAccessPolicy.canTrainerAccess(trainerId, playerId)) {
            throw new SecurityException("Active trainer assignment and current athlete consent are required");
        }
        
        Player player = playerRepository.findById(playerId);
        if (player == null) {
            return Optional.empty();
        }
        
        ProgressTrackingService.ProgressSummary summary = progressTrackingService.getProgressSummary(playerId);
        List<AthleteGoal> activeGoals = athleteGoalRepository.findActiveGoals(playerId);
        List<Map<String, Object>> feedbackHistory = trainerFeedbackRepository.findByPlayerId(playerId).stream()
                .map(this::toFeedbackHistoryDto)
                .toList();
        List<WorkoutSession> recentWorkouts = workoutSessionRepository.findByPlayerAndStatus(playerId, "COMPLETED");
        if (recentWorkouts.size() > 5) {
            recentWorkouts = recentWorkouts.subList(0, 5);
        }
        
        Map<String, Object> details = new HashMap<>();
        details.put("playerId", player.getId());
        details.put("username", player.getUsername());
        details.put("displayName", player.getDisplayName());
        details.put("avatarUrl", player.getAvatarUrl());
        details.put("birthDate", player.getBirthDate());
        details.put("heightCm", player.getHeightCm());
        details.put("weightKg", player.getWeightKg());
        details.put("wingspanCm", player.getWingspanCm());
        details.put("verticalJumpCm", player.getVerticalJumpCm());
        details.put("level", player.getLevel());
        details.put("dominantHand", player.getDominantHand());
        details.put("country", player.getCountry());
        details.put("city", player.getCity());
        
        if (player.getPreferredPosition() != null) {
            details.put("preferredPosition", player.getPreferredPosition().getLabel());
        }
        
        details.put("progress", summary);
        details.put("activeGoals", activeGoals);
        details.put("feedbackHistory", feedbackHistory);
        details.put("recentWorkouts", recentWorkouts);
        
        return Optional.of(details);
    }

    /**
     * Convert feedback entities to a serialization-safe response shape.
     * Never expose Hibernate lazy proxies through the REST response.
     */
    private Map<String, Object> toFeedbackHistoryDto(TrainerFeedback feedback) {
        Map<String, Object> dto = new LinkedHashMap<>();
        dto.put("id", feedback.getId());
        dto.put("trainer_id", feedback.getTrainer() != null ? feedback.getTrainer().getId() : null);
        dto.put("player_id", feedback.getPlayer() != null ? feedback.getPlayer().getId() : null);
        dto.put("feedback", feedback.getFeedback());
        dto.put("created_at", feedback.getCreatedAt());
        return dto;
    }

    /**
     * Add feedback or notes for a player
     */
    @Transactional
    public void addPlayerFeedback(UUID trainerId, UUID playerId, String feedback) {
        log.info("Adding feedback for player {} from trainer {}", playerId, trainerId);
        
        // A social follow is not an authorization to write private athlete feedback.
        if (!athleteDataAccessPolicy.canTrainerAccess(trainerId, playerId)) {
            throw new SecurityException("Active trainer assignment and current athlete consent are required");
        }
        
        User trainer = userRepository.findById(trainerId);
        if (trainer == null) {
            throw new IllegalArgumentException("Trainer not found");
        }
        
        User player = userRepository.findById(playerId);
        if (player == null) {
            throw new IllegalArgumentException("Player not found");
        }
        
        TrainerFeedback tf = new TrainerFeedback();
        tf.setTrainer(trainer);
        tf.setPlayer(player);
        tf.setFeedback(feedback);
        tf.setCreatedAt(OffsetDateTime.now());
        
        trainerFeedbackRepository.persist(tf);
        log.info("Feedback persisted successfully: {}", feedback);
    }

    /**
     * Get trainer statistics
     */
    public Map<String, Object> getTrainerStats(UUID trainerId) {
        log.info("Getting stats for trainer: {}", trainerId);
        
        long followCount = trainerFollowRepository.countByTrainerId(trainerId);
        
        return Map.of(
            "followedPlayers", followCount,
            "trainerId", trainerId
        );
    }
}
