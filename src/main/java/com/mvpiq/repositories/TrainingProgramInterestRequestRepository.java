package com.mvpiq.repositories;

import com.mvpiq.model.TrainingProgramInterestRequest;
import io.quarkus.hibernate.orm.panache.PanacheRepositoryBase;
import jakarta.enterprise.context.ApplicationScoped;

import java.util.List;
import java.util.UUID;

@ApplicationScoped
public class TrainingProgramInterestRequestRepository implements PanacheRepositoryBase<TrainingProgramInterestRequest, UUID> {
    public TrainingProgramInterestRequest findLatestByProgramAndAthlete(UUID programId, UUID athleteId) {
        return find("program.id = ?1 and athlete.id = ?2 order by createdAt desc", programId, athleteId).firstResult();
    }

    public List<TrainingProgramInterestRequest> findByAthlete(UUID athleteId) {
        return list("athlete.id = ?1 order by createdAt desc", athleteId);
    }

    public List<TrainingProgramInterestRequest> findByTrainer(UUID trainerId) {
        return list("trainer.id = ?1 order by createdAt desc", trainerId);
    }
}
