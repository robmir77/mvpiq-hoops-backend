package com.mvpiq.service.notification;

import com.mvpiq.enums.NotificationType;
import com.mvpiq.model.Notification;
import com.mvpiq.model.User;
import com.mvpiq.repositories.NotificationRepository;
import io.quarkus.logging.Log;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import lombok.extern.slf4j.Slf4j;

import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;

@ApplicationScoped
@Slf4j
public class NotificationService {

    @Inject
    NotificationRepository notificationRepository;

    @Inject
    FirebaseService firebaseService;

    @Transactional
    public Notification createNotification(UUID userId, String title, String message, NotificationType type, Map<String, String> data) {
        Notification notification = Notification.builder()
                .user(User.builder().id(userId).build())
                .title(title)
                .message(message)
                .type(type)
                .data(data)
                .build();

        notificationRepository.persist(notification);
        log.info("Created notification for user {}: {}", userId, title);

        // Send push notification
        if (firebaseService.isInitialized()) {
            firebaseService.sendNotification(userId, title, message, data);
        }

        return notification;
    }

    @Transactional
    public Notification createNotificationWithoutPush(UUID userId, String title, String message, NotificationType type, Map<String, String> data) {
        Notification notification = Notification.builder()
                .user(User.builder().id(userId).build())
                .title(title)
                .message(message)
                .type(type)
                .data(data)
                .build();

        notificationRepository.persist(notification);
        log.info("Created notification without push for user {}: {}", userId, title);

        return notification;
    }

    @Transactional
    public void sendTrainingProgramGeneratedNotification(UUID userId, String programTitle) {
        Map<String, String> data = Map.of(
                "type", "TRAINING_PROGRAM_GENERATED",
                "programTitle", programTitle,
                "action", "OPEN_TRAINING_PROGRAM"
        );

        createNotification(userId, 
                "Programma di Allenamento Generato", 
                "Il tuo nuovo programma di allenamento \"" + programTitle + "\" è pronto!", 
                NotificationType.TRAINING_PROGRAM_GENERATED, 
                data);
    }

    @Transactional
    public void sendTrainingProgramAssignedNotification(UUID athleteId, UUID assignmentId,
                                                         UUID programId, String programTitle,
                                                         String trainerName) {
        Map<String, String> data = Map.of(
                "type", "TRAINING_PROGRAM_ASSIGNED",
                "action", "OPEN_TRAINING_ASSIGNMENT",
                "assignmentId", assignmentId.toString(),
                "programId", programId.toString()
        );
        createNotificationWithoutPush(
                athleteId,
                "Nuovo programma assegnato",
                (trainerName == null || trainerName.isBlank() ? "Il tuo Trainer" : trainerName)
                        + " ti ha assegnato il programma: " + programTitle,
                NotificationType.TRAINING_PROGRAM_ASSIGNED,
                data
        );
    }

    @Transactional
    public void sendTrainingProgramInterestRequestedNotification(UUID trainerId, UUID requestId,
                                                                  UUID programId, String programTitle,
                                                                  String athleteName) {
        Map<String, String> data = Map.of(
                "type", "TRAINING_PROGRAM_INTEREST_REQUESTED",
                "action", "OPEN_TRAINER_PROGRAM_INTERESTS",
                "requestId", requestId.toString(),
                "programId", programId.toString()
        );
        createNotificationWithoutPush(
                trainerId,
                "Nuova richiesta per un programma",
                (athleteName == null || athleteName.isBlank() ? "Un atleta" : athleteName)
                        + " è interessato al programma: " + programTitle,
                NotificationType.TRAINING_PROGRAM_INTEREST_REQUESTED,
                data
        );
    }

    @Transactional
    public void sendTrainingProgramInterestRespondedNotification(UUID athleteId, UUID requestId,
                                                                 UUID programId, String programTitle,
                                                                 String status) {
        Map<String, String> data = Map.of(
                "type", "TRAINING_PROGRAM_INTEREST_RESPONDED",
                "action", "OPEN_PROGRAM_INTEREST_REQUESTS",
                "requestId", requestId.toString(),
                "programId", programId.toString(),
                "status", status
        );
        createNotificationWithoutPush(
                athleteId,
                "Aggiornamento richiesta programma",
                "La tua richiesta per \"" + programTitle + "\" è stata "
                        + ("ACCEPTED".equals(status) ? "accettata dal Trainer." : "rifiutata dal Trainer."),
                NotificationType.TRAINING_PROGRAM_INTEREST_RESPONDED,
                data
        );
    }

    @Transactional
    public void sendTrainerDataAccessConsentNotification(UUID trainerId, UUID athleteId,
                                                         String athleteName, boolean granted) {
        String type = granted ? "TRAINER_DATA_ACCESS_GRANTED" : "TRAINER_DATA_ACCESS_REVOKED";
        Map<String, String> data = Map.of(
                "type", type,
                "action", "OPEN_TRAINER_PROGRAMS",
                "athleteId", athleteId.toString()
        );
        createNotificationWithoutPush(
                trainerId,
                granted ? "Consenso atleta ricevuto" : "Consenso atleta revocato",
                (athleteName == null || athleteName.isBlank() ? "L’atleta" : athleteName)
                        + (granted
                            ? " ha autorizzato l’accesso ai dati. Puoi assegnare un programma."
                            : " ha revocato il consenso e l’incarico Trainer-atleta è terminato."),
                granted ? NotificationType.TRAINER_DATA_ACCESS_GRANTED : NotificationType.TRAINER_DATA_ACCESS_REVOKED,
                data
        );
    }

    @Transactional
    public void sendGuardianRelationshipNotification(UUID recipientId, UUID relationshipId,
                                                     String title, String message, String status) {
        Map<String, String> data = Map.of(
                "type", "GUARDIAN_RELATIONSHIP_UPDATED",
                "action", "OPEN_GUARDIAN_SETTINGS",
                "relationshipId", relationshipId.toString(),
                "status", status
        );
        createNotificationWithoutPush(
                recipientId,
                title,
                message,
                NotificationType.GUARDIAN_RELATIONSHIP_UPDATED,
                data
        );
    }

    @Transactional
    public void sendGoalAchievedNotification(UUID userId, String goalTitle) {
        Map<String, String> data = Map.of(
                "type", "GOAL_ACHIEVED",
                "goalTitle", goalTitle,
                "action", "OPEN_GOAL"
        );

        createNotification(userId, 
                "Obiettivo Raggiunto!", 
                "Congratulazioni! Hai raggiunto l'obiettivo: " + goalTitle, 
                NotificationType.GOAL_ACHIEVED, 
                data);
    }

    @Transactional
    public void sendScheduledTrainingReminderNotification(UUID userId, UUID programId,
                                                           String programTitle, String skillFocus,
                                                           String scheduledAt, String scheduleKey) {
        sendScheduledTrainingReminderNotification(userId, programId, null, programTitle, skillFocus, scheduledAt, scheduleKey);
    }

    @Transactional
    public void sendScheduledTrainingReminderNotification(UUID userId, UUID programId, UUID sessionId,
                                                           String sessionTitle, String skillFocus,
                                                           String scheduledAt, String scheduleKey) {
        Map<String, String> data = new java.util.HashMap<>();
        data.put("type", "TRAINING_REMINDER");
        data.put("action", "OPEN_TRAINING_SESSION");
        data.put("programId", programId.toString());
        if (sessionId != null) data.put("sessionId", sessionId.toString());
        data.put("skillFocus", skillFocus == null ? "GENERAL" : skillFocus);
        data.put("scheduledAt", scheduledAt);
        data.put("scheduleKey", scheduleKey);

        String title = "È ora di allenarti";
        String message = "È il momento della sessione: " + sessionTitle;
        if (!firebaseService.isInitialized()) {
            log.warn("Firebase is not initialized; storing the training reminder in the in-app inbox without push");
            createNotificationWithoutPush(userId, title, message, NotificationType.TRAINING_REMINDER, data);
            return;
        }
        if (!firebaseService.hasActiveDeviceTokens(userId)) {
            log.warn("User has no active device token; storing the training reminder in the in-app inbox without push");
            createNotificationWithoutPush(userId, title, message, NotificationType.TRAINING_REMINDER, data);
            return;
        }
        createNotification(userId, title, message, NotificationType.TRAINING_REMINDER, data);
    }

    @Transactional
    public void sendTrainingReminderNotification(UUID userId, String sessionTitle) {
        Map<String, String> data = Map.of(
                "type", "TRAINING_REMINDER",
                "sessionTitle", sessionTitle,
                "action", "OPEN_TRAINING_SESSION"
        );

        createNotification(userId, 
                "Promemoria Allenamento", 
                "Non dimenticare la tua sessione: " + sessionTitle, 
                NotificationType.TRAINING_REMINDER, 
                data);
    }

    @Transactional
    public void sendVideoAnalysisCompletedNotification(UUID userId, String analysisResult) {
        Map<String, String> data = Map.of(
                "type", "VIDEO_ANALYSIS_COMPLETED",
                "analysisResult", analysisResult,
                "action", "OPEN_ANALYSIS"
        );

        createNotification(userId, 
                "Analisi Video Completata", 
                "La tua analisi video è pronta: " + analysisResult, 
                NotificationType.VIDEO_ANALYSIS_COMPLETED, 
                data);
    }

    @Transactional
    public void sendTeamInvitationNotification(UUID userId, String teamName) {
        Map<String, String> data = Map.of(
                "type", "TEAM_INVITATION",
                "teamName", teamName,
                "action", "OPEN_TEAM_INVITATION"
        );

        createNotification(userId, 
                "Invito Squadra", 
                "Sei stato invitato a unirti alla squadra: " + teamName, 
                NotificationType.TEAM_INVITATION, 
                data);
    }

    @Transactional
    public void sendSystemAnnouncementNotification(String title, String message) {
        // This would be sent to all users - implementation depends on requirements
        log.info("System announcement: {} - {}", title, message);
    }

    @Transactional
    public void markNotificationAsRead(UUID notificationId, UUID authenticatedUserId) {
        Notification notification = notificationRepository.findById(notificationId);
        if (notification == null) {
            throw new jakarta.ws.rs.NotFoundException("Notification not found");
        }
        if (notification.getUser() == null || !authenticatedUserId.equals(notification.getUser().getId())) {
            throw new jakarta.ws.rs.ForbiddenException("You can only update your own notifications");
        }
        if (!notification.isRead()) {
            notification.markAsRead();
            notificationRepository.persist(notification);
            log.info("Marked notification as read: {}", notificationId);
        }
    }

    @Transactional
    public void markAllNotificationsAsRead(UUID userId) {
        notificationRepository.markAsReadByUserId(userId);
        log.info("Marked all notifications as read for user: {}", userId);
    }

    public java.util.List<Notification> getUserNotifications(UUID userId) {
        return notificationRepository.findByUserId(userId);
    }

    public java.util.List<Notification> getUnreadNotifications(UUID userId) {
        return notificationRepository.findUnreadByUserId(userId);
    }

    public java.util.List<Notification> getRecentNotifications(UUID userId, int limit) {
        return notificationRepository.findRecentByUserId(userId, limit);
    }

    public long getUnreadCount(UUID userId) {
        return notificationRepository.countUnreadByUserId(userId);
    }

    @Transactional
    public void deleteOldNotifications() {
        OffsetDateTime cutoffDate = OffsetDateTime.now().minusMonths(3);
        notificationRepository.deleteOldNotifications(cutoffDate);
        log.info("Deleted notifications older than 3 months");
    }

    @Transactional
    public void deleteUserNotifications(UUID userId) {
        notificationRepository.deleteByUserId(userId);
        log.info("Deleted all notifications for user: {}", userId);
    }
}
