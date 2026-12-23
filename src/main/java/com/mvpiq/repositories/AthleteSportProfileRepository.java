package com.mvpiq.repositories;

import com.mvpiq.model.AthleteSportProfile;
import io.quarkus.hibernate.orm.panache.PanacheRepositoryBase;
import jakarta.enterprise.context.ApplicationScoped;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@ApplicationScoped
public class AthleteSportProfileRepository implements PanacheRepositoryBase<AthleteSportProfile, UUID> {

    public List<AthleteSportProfile> findByAthleteUserId(UUID userId) {
        return list("athleteProfile.userId", userId);
    }

    public Optional<AthleteSportProfile> findByAthleteUserIdAndSportCode(UUID userId, String sportCode) {
        return find("athleteProfile.userId = ?1 and sport.code = ?2", userId, sportCode)
                .firstResultOptional();
    }
}
