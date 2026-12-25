package com.mvpiq.repositories;

import com.mvpiq.model.TrainerAthleteAssignment;
import io.quarkus.hibernate.orm.panache.PanacheRepositoryBase;
import jakarta.enterprise.context.ApplicationScoped;

import java.util.List;
import java.util.UUID;

@ApplicationScoped
public class TrainerAthleteAssignmentRepository implements PanacheRepositoryBase<TrainerAthleteAssignment, UUID> {

    public List<TrainerAthleteAssignment> findActiveByTrainerId(UUID trainerId) {
        return list("trainer.id = ?1 and status = 'ACTIVE' and startsAt <= CURRENT_TIMESTAMP and (endsAt is null or endsAt >= CURRENT_TIMESTAMP)", trainerId);
    }

    public List<TrainerAthleteAssignment> findActiveByAthleteId(UUID athleteId) {
        return list("athlete.userId = ?1 and status = 'ACTIVE' and startsAt <= CURRENT_TIMESTAMP and (endsAt is null or endsAt >= CURRENT_TIMESTAMP)", athleteId);
    }

    public TrainerAthleteAssignment findActiveAssignment(UUID trainerId, UUID athleteId) {
        return find("trainer.id = ?1 and athlete.userId = ?2 and status = 'ACTIVE' and startsAt <= CURRENT_TIMESTAMP and (endsAt is null or endsAt >= CURRENT_TIMESTAMP)",
                trainerId, athleteId).firstResult();
    }

    public boolean existsActiveAssignment(UUID trainerId, UUID athleteId) {
        return count("trainer.id = ?1 and athlete.userId = ?2 and status = 'ACTIVE' and startsAt <= CURRENT_TIMESTAMP and (endsAt is null or endsAt >= CURRENT_TIMESTAMP)",
                trainerId, athleteId) > 0;
    }
}
