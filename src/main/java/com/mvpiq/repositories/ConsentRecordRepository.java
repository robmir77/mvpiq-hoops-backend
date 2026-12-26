package com.mvpiq.repositories;

import com.mvpiq.model.ConsentRecord;
import io.quarkus.hibernate.orm.panache.PanacheRepositoryBase;
import jakarta.enterprise.context.ApplicationScoped;

import java.util.List;
import java.util.UUID;

@ApplicationScoped
public class ConsentRecordRepository implements PanacheRepositoryBase<ConsentRecord, UUID> {

    public List<ConsentRecord> findHistory(UUID subjectUserId, String consentType) {
        return list("subject.id = ?1 and consentType = ?2 order by occurredAt desc, createdAt desc",
                subjectUserId, consentType);
    }

    public List<ConsentRecord> findHistoryForTrainer(UUID subjectUserId, String consentType, UUID trainerId) {
        return list("subject.id = ?1 and consentType = ?2 and trainer.id = ?3 order by occurredAt desc, createdAt desc",
                subjectUserId, consentType, trainerId);
    }

    public ConsentRecord findLatest(UUID subjectUserId, String consentType) {
        return find("subject.id = ?1 and consentType = ?2 order by occurredAt desc, createdAt desc",
                subjectUserId, consentType).firstResult();
    }

    public List<ConsentRecord> findByGuardianRelationship(UUID relationshipId) {
        return findByGuardianRelationship(relationshipId, "TRAINER_DATA_ACCESS");
    }

    public List<ConsentRecord> findByGuardianRelationship(UUID relationshipId, String consentType) {
        return list("guardianRelationship.id = ?1 and consentType = ?2 order by occurredAt desc, createdAt desc",
                relationshipId, consentType);
    }

    public ConsentRecord findLatestForEvidence(UUID subjectUserId, String consentType, String evidenceReference) {
        return find("subject.id = ?1 and consentType = ?2 and evidenceReference = ?3 order by occurredAt desc, createdAt desc",
                subjectUserId, consentType, evidenceReference).firstResult();
    }

    public ConsentRecord findLatestForTrainer(UUID subjectUserId, String consentType, UUID trainerId) {
        return find("subject.id = ?1 and consentType = ?2 and trainer.id = ?3 order by occurredAt desc, createdAt desc",
                subjectUserId, consentType, trainerId).firstResult();
    }
}
