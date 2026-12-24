package com.mvpiq.repositories;

import com.mvpiq.model.TrainingAssignmentSession;
import io.quarkus.hibernate.orm.panache.PanacheRepositoryBase;
import jakarta.enterprise.context.ApplicationScoped;
import java.util.List;
import java.util.UUID;

@ApplicationScoped
public class TrainingAssignmentSessionRepository implements PanacheRepositoryBase<TrainingAssignmentSession, UUID> {
    public List<TrainingAssignmentSession> findCompletedByAthlete(UUID athleteId) {
        return list("assignment.athlete.id = ?1 AND status = 'COMPLETED' ORDER BY completedAt DESC", athleteId);
    }

    public List<TrainingAssignmentSession> findForAthleteWeeklyProgress(UUID athleteId, java.time.OffsetDateTime start, java.time.OffsetDateTime end) {
        return list("assignment.athlete.id = ?1 AND status <> 'CANCELLED' AND ((scheduledAt >= ?2 AND scheduledAt < ?3) OR (completedAt >= ?2 AND completedAt < ?3)) ORDER BY scheduledAt ASC", athleteId, start, end);
    }

    public List<TrainingAssignmentSession> findByAssignment(UUID assignmentId) {
        return list("assignment.id = ?1 ORDER BY scheduledAt ASC, weekNumber ASC, sessionNumber ASC", assignmentId);
    }
}