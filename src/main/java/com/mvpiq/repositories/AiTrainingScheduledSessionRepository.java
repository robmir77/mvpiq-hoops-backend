package com.mvpiq.repositories;

import com.mvpiq.model.AiTrainingScheduledSession;
import io.quarkus.hibernate.orm.panache.PanacheRepositoryBase;
import jakarta.enterprise.context.ApplicationScoped;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@ApplicationScoped
public class AiTrainingScheduledSessionRepository implements PanacheRepositoryBase<AiTrainingScheduledSession, UUID> {
    public boolean isTableAvailable() {
        Object result = getEntityManager().createNativeQuery(
                "SELECT to_regclass('public.ai_training_scheduled_sessions') IS NOT NULL").getSingleResult();
        return Boolean.TRUE.equals(result);
    }

    public List<AiTrainingScheduledSession> findDueBetween(OffsetDateTime from, OffsetDateTime to) {
        return list("status = 'PLANNED' AND scheduledAt >= ?1 AND scheduledAt < ?2 ORDER BY scheduledAt", from, to);
    }

    public long countForProgram(UUID programId) { return count("trainingProgram.id", programId); }

    public List<AiTrainingScheduledSession> findForAthlete(UUID athleteId, OffsetDateTime from, OffsetDateTime to) {
        return list("athlete.id = ?1 AND status <> 'CANCELLED' AND scheduledAt >= ?2 AND scheduledAt < ?3 ORDER BY scheduledAt",
                athleteId, from, to);
    }

    public long cancelPlannedForOtherPrograms(UUID athleteId, UUID activeProgramId) {
        return update("status = 'CANCELLED' WHERE athlete.id = ?1 AND trainingProgram.id <> ?2 AND status = 'PLANNED'",
                athleteId, activeProgramId);
    }

    public List<AiTrainingScheduledSession> findRecentCompletedForAthlete(UUID athleteId, int limit) {
        return find("athlete.id = ?1 AND status = 'COMPLETED' ORDER BY completedAt DESC", athleteId)
                .page(0, Math.max(1, Math.min(limit, 20))).list();
    }

    public Optional<AiTrainingScheduledSession> findOwned(UUID sessionId, UUID athleteId) {
        return find("id = ?1 AND athlete.id = ?2", sessionId, athleteId).firstResultOptional();
    }
}
