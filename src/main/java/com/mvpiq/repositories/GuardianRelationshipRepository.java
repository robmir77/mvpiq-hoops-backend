package com.mvpiq.repositories;

import com.mvpiq.model.GuardianRelationship;
import io.quarkus.hibernate.orm.panache.PanacheRepositoryBase;
import jakarta.enterprise.context.ApplicationScoped;

import java.util.List;
import java.util.UUID;

@ApplicationScoped
public class GuardianRelationshipRepository implements PanacheRepositoryBase<GuardianRelationship, UUID> {

    public List<GuardianRelationship> findVerifiedByAthleteId(UUID athleteId) {
        return list("athlete.userId = ?1 and status = 'VERIFIED' and verifiedAt is not null and verifiedBy is not null and acceptedAt is not null and acceptedBy is not null and verificationReference is not null and verificationReference <> ''", athleteId);
    }

    public List<GuardianRelationship> findVerifiedByGuardianId(UUID guardianId) {
        return list("guardian.id = ?1 and status = 'VERIFIED' and verifiedAt is not null and verifiedBy is not null and acceptedAt is not null and acceptedBy is not null and verificationReference is not null and verificationReference <> ''", guardianId);
    }

    public List<GuardianRelationship> findByGuardianId(UUID guardianId) {
        return list("guardian.id = ?1 order by createdAt desc", guardianId);
    }

    public List<GuardianRelationship> findByAthleteId(UUID athleteId) {
        return list("athlete.userId = ?1 order by createdAt desc", athleteId);
    }

    public List<GuardianRelationship> findPending() {
        return list("status = 'PENDING' and acceptedAt is not null and acceptedBy is not null order by createdAt asc");
    }

    public boolean hasVerifiedRelationship(UUID athleteId, UUID guardianId) {
        return count("athlete.userId = ?1 and guardian.id = ?2 and status = 'VERIFIED' and verifiedAt is not null and verifiedBy is not null and acceptedAt is not null and acceptedBy is not null and verificationReference is not null and verificationReference <> ''",
                athleteId, guardianId) > 0;
    }
}
