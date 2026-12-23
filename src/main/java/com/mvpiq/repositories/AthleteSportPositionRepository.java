package com.mvpiq.repositories;

import com.mvpiq.model.AthleteSportPosition;
import io.quarkus.hibernate.orm.panache.PanacheRepositoryBase;
import jakarta.enterprise.context.ApplicationScoped;

import java.util.List;
import java.util.UUID;

@ApplicationScoped
public class AthleteSportPositionRepository implements PanacheRepositoryBase<AthleteSportPosition, UUID> {

    public List<AthleteSportPosition> findByAthleteSportProfileId(UUID profileId) {
        return list("athleteSportProfile.id", profileId);
    }
}
