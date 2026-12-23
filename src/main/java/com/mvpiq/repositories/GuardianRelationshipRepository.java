package com.mvpiq.repositories;

import com.mvpiq.model.GuardianRelationship;
import io.quarkus.hibernate.orm.panache.PanacheRepositoryBase;
import jakarta.enterprise.context.ApplicationScoped;

import java.util.List;
import java.util.UUID;

@ApplicationScoped
public class GuardianRelationshipRepository implements PanacheRepositoryBase<GuardianRelationship, UUID> {

    public List<GuardianRelationship> findVerifiedByAthleteId(UUID athleteId) {
        return list("athlete.userId = ?1 and status = 'VERIFIED' and verifiedAt is not null", athleteId);
    }

    public List<GuardianRelationship> findVerifiedByGuardianId(UUID guardianId) {
        return list("guardian.id = ?1 and status = 'VERIFIED' and verifiedAt is not null", guardianId);
    }

    public boolean hasVerifiedRelationship(UUID athleteId, UUID guardianId) {
        return count("athlete.userId = ?1 and guardian.id = ?2 and status = 'VERIFIED' and verifiedAt is not null",
                athleteId, guardianId) > 0;
    }
}
