package com.mvpiq.repositories;

import com.mvpiq.model.TrainingProgram;
import com.mvpiq.enums.GenerationStatus;
import io.quarkus.hibernate.orm.panache.PanacheRepositoryBase;
import jakarta.enterprise.context.ApplicationScoped;

import java.util.List;
import java.util.UUID;

@ApplicationScoped
public class TrainingProgramRepository implements PanacheRepositoryBase<TrainingProgram, UUID> {

    public List<TrainingProgram> findPublicPrograms() {
        return list("isPublic = true ORDER BY createdAt DESC");
    }

    public List<TrainingProgram> findByAuthor(UUID authorId) {
        return list("author.id = ?1 ORDER BY createdAt DESC", authorId);
    }
    
    public List<TrainingProgram> findByOwnerId(UUID ownerId) {
        return list("owner.id = ?1 ORDER BY createdAt DESC", ownerId);
    }
    
    public List<TrainingProgram> findByAthleteId(UUID athleteId) {
        return list("owner.id = ?1 AND generatedByAi = true ORDER BY createdAt DESC", athleteId);
    }
    
    public List<TrainingProgram> findByGenerationStatus(String status) {
        return list("generationStatus = ?1", status);
    }

    public List<TrainingProgram> findCompletedAiProgramsForReminders() {
        return list("generatedByAi = true AND isActive = true AND generationStatus = ?1 AND owner.deletedAt IS NULL AND owner.status = 'ACTIVE'",
                GenerationStatus.COMPLETED);
    }

    public long deactivateOtherActiveAiPrograms(UUID ownerId, UUID activeProgramId) {
        return update("isActive = false WHERE owner.id = ?1 AND generatedByAi = true AND isActive = true AND id <> ?2",
                ownerId, activeProgramId);
    }
}