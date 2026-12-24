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

    /** Public trainer directory: only active users who explicitly enabled public visibility. */
    @Transactional
    public List<Map<String, Object>> searchPublicTrainers(String query) {
        String normalized = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        if (normalized.length() > 80) {
            throw new jakarta.ws.rs.BadRequestException("Search query is too long");
        }

        List<User> candidates = userRepository.find(
                "publicProfile = true and deletedAt is null and status = ?1 "
                        + "and id in (select assignment.user.id from UserRoleAssignment assignment "
                        + "where assignment.role.code = ?2)",
                "ACTIVE", "TRAINER").page(0, 100).list();

        return candidates.stream()
                .filter(user -> normalized.isEmpty()
                        || (user.getDisplayName() != null && user.getDisplayName().toLowerCase(Locale.ROOT).contains(normalized))
                        || (user.getBio() != null && user.getBio().toLowerCase(Locale.ROOT).contains(normalized)))
                .limit(50)
                .map(user -> {
                    Map<String, Object> profile = new LinkedHashMap<>();
                    profile.put("id", user.getId());
                    profile.put("userId", user.getId());
                    profile.put("displayName", user.getDisplayName() == null || user.getDisplayName().isBlank()
                            ? "Trainer" : user.getDisplayName().trim());
                    profile.put("avatarUrl", user.getAvatarUrl());
                    profile.put("bio", user.getBio());
                    profile.put("isVerified", Boolean.TRUE.equals(user.getVerified()));
                    return profile;
                })
                .toList();
    }

    /** Re-checks public visibility before returning a trainer detail card. */
    @Transactional
    public Optional<Map<String, Object>> getPublicTrainerProfile(UUID trainerId) {
        return userRepository.find(
                        "id = ?1 and publicProfile = true and deletedAt is null and status = ?2 "
                                + "and id in (select assignment.user.id from UserRoleAssignment assignment "
                                + "where assignment.role.code = ?3)",
                        trainerId, "ACTIVE", "TRAINER")
                .firstResultOptional()
                .map(user -> {
                    Map<String, Object> profile = new LinkedHashMap<>();
                    profile.put("id", user.getId());
                    profile.put("userId", user.getId());
                    profile.put("displayName", user.getDisplayName() == null || user.getDisplayName().isBlank()
                            ? "Trainer" : user.getDisplayName().trim());
                    profile.put("avatarUrl", user.getAvatarUrl());
                    profile.put("bio", user.getBio());
                    profile.put("isVerified", Boolean.TRUE.equals(user.getVerified()));
                    return profile;
                });
    }

    @Transactional
    public TrainerFollows followPlayer(UUID trainerId, UUID playerId) {
        log.info("Trainer {} following player {}", trainerId, playerId);
        
        // Check if trainer exists and has trainer role
        User trainer = userRepository.findById(trainerId);
        if (trainer == null || trainer.getDeletedAt() != null || !"ACTIVE".equals(trainer.getStatus())) {
            throw new IllegalArgumentException("Trainer not found or inactive: " + trainerId);
        }
        
        // Check if user has trainer role using RBAC
        boolean hasTrainerRole = userRoleRepository.findByUserId(trainerId).stream()
                .anyMatch(ur -> "TRAINER".equals(ur.getRole().getCode()));
        
        if (!hasTrainerRole) {
            throw new IllegalArgumentException("User is not a trainer: " + trainerId);
        }
        
        // A social follow is available only for player profiles explicitly made public.
        User player = userRepository.findById(playerId);
        if (!(player instanceof Player athlete)
                || athlete.getDeletedAt() != null
                || !"ACTIVE".equals(athlete.getStatus())
                || !Boolean.TRUE.equals(athlete.getPublicProfile())) {
            throw new IllegalArgumentException("Public player profile not found");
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
