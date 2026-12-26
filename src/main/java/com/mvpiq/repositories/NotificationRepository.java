package com.mvpiq.repositories;

import com.mvpiq.model.Notification;
import com.mvpiq.enums.NotificationType;
import io.quarkus.hibernate.orm.panache.PanacheRepositoryBase;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import jakarta.enterprise.context.ApplicationScoped;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

@ApplicationScoped
public class NotificationRepository implements PanacheRepositoryBase<Notification, UUID> {

    @Inject
    EntityManager entityManager;

    public boolean tryAcquireTrainingReminderLock(String scheduleKey) {
        Object result = entityManager.createNativeQuery(
                "SELECT pg_try_advisory_xact_lock(hashtext(CAST(?1 AS text))::bigint)")
                .setParameter(1, scheduleKey)
                .getSingleResult();
        return Boolean.TRUE.equals(result);
    }

    public boolean existsTrainingReminder(UUID userId, String scheduleKey) {
        Number count = (Number) entityManager.createNativeQuery(
                "SELECT COUNT(*) FROM notifications WHERE user_id = ?1 AND type = 'TRAINING_REMINDER' AND data ->> 'scheduleKey' = ?2")
                .setParameter(1, userId)
                .setParameter(2, scheduleKey)
                .getSingleResult();
        return count.longValue() > 0;
    }

    public List<Notification> findByUserId(UUID userId) {
        return list("user.id = ?1 ORDER BY createdAt DESC", userId);
    }

    public List<Notification> findUnreadByUserId(UUID userId) {
        return list("user.id = ?1 AND readAt IS NULL ORDER BY createdAt DESC", userId);
    }

    public List<Notification> findByUserIdAndType(UUID userId, NotificationType type) {
        return list("user.id = ?1 AND type = ?2 ORDER BY createdAt DESC", userId, type);
    }

    public List<Notification> findRecentByUserId(UUID userId, int limit) {
        return find("user.id = ?1 ORDER BY createdAt DESC", userId)
                .page(0, limit)
                .list();
    }

    public long countUnreadByUserId(UUID userId) {
        return count("user.id = ?1 AND readAt IS NULL", userId);
    }

    public void markAsReadByUserId(UUID userId) {
        update("readAt = ?1 WHERE user.id = ?2 AND readAt IS NULL", 
                OffsetDateTime.now(), userId);
    }

    public void deleteOldNotifications(OffsetDateTime cutoffDate) {
        delete("createdAt < ?1", cutoffDate);
    }

    public void deleteByUserId(UUID userId) {
        delete("user.id = ?1", userId);
    }
}
