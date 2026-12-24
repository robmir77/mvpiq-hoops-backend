package com.mvpiq.repositories;

import com.mvpiq.model.TrainingProgramAssignment;
import io.quarkus.hibernate.orm.panache.PanacheRepositoryBase;
import jakarta.enterprise.context.ApplicationScoped;

import java.util.List;
import java.util.UUID;

@ApplicationScoped
public class TrainingProgramAssignmentRepository implements PanacheRepositoryBase<TrainingProgramAssignment, UUID> {

    public List<TrainingProgramAssignment> findByTrainer(UUID trainerId) {
        return list("trainer.id = ?1 ORDER BY createdAt DESC", trainerId);
    }

    public List<TrainingProgramAssignment> findByAthlete(UUID athleteId) {
        return list("athlete.id = ?1 ORDER BY CASE status WHEN 'IN_PROGRESS' THEN 0 WHEN 'ASSIGNED' THEN 1 WHEN 'COMPLETED' THEN 2 ELSE 3 END, startsAt ASC, createdAt DESC", athleteId);
    }

    public boolean existsActive(UUID programId, UUID athleteId) {
        return count("program.id = ?1 AND athlete.id = ?2 AND status IN ('ASSIGNED', 'IN_PROGRESS')", programId, athleteId) > 0;
    }
}
