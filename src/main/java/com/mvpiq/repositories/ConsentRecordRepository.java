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

    public ConsentRecord findLatest(UUID subjectUserId, String consentType) {
        return find("subject.id = ?1 and consentType = ?2 order by occurredAt desc, createdAt desc",
                subjectUserId, consentType).firstResult();
    }
}
