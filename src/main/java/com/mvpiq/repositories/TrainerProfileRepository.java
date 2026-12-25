package com.mvpiq.repositories;

import com.mvpiq.model.TrainerProfile;
import io.quarkus.hibernate.orm.panache.PanacheRepositoryBase;
import jakarta.enterprise.context.ApplicationScoped;

import java.util.Optional;
import java.util.UUID;

@ApplicationScoped
public class TrainerProfileRepository implements PanacheRepositoryBase<TrainerProfile, UUID> {
    public Optional<TrainerProfile> findByUserId(UUID userId) {
        return find("user.id", userId).firstResultOptional();
    }
}
