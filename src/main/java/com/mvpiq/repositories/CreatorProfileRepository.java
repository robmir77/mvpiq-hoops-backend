package com.mvpiq.repositories;

import com.mvpiq.model.CreatorProfile;
import io.quarkus.hibernate.orm.panache.PanacheRepositoryBase;
import jakarta.enterprise.context.ApplicationScoped;

import java.util.Optional;
import java.util.UUID;

@ApplicationScoped
public class CreatorProfileRepository implements PanacheRepositoryBase<CreatorProfile, UUID> {
    public Optional<CreatorProfile> findByUserId(UUID userId) {
        return find("user.id", userId).firstResultOptional();
    }
}
