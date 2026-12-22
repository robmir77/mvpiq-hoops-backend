package com.mvpiq.repositories;

import com.mvpiq.model.Exercise;
import io.quarkus.hibernate.orm.panache.PanacheRepositoryBase;
import jakarta.enterprise.context.ApplicationScoped;

import java.util.List;
import java.util.UUID;

@ApplicationScoped
public class ExerciseRepository implements PanacheRepositoryBase<Exercise, UUID> {

    public List<Exercise> findByOwnerId(UUID ownerId) {
        return find("owner.id", ownerId).list();
    }

    public List<Exercise> findByCategory(String category) {
        return find("category = ?1 and owner.publicProfile = true and owner.deletedAt is null and owner.status = 'ACTIVE'", category).list();
    }

    public List<Exercise> findByDifficulty(String difficulty) {
        return find("difficulty = ?1 and owner.publicProfile = true and owner.deletedAt is null and owner.status = 'ACTIVE'", difficulty).list();
    }

    public List<Exercise> findByMediaType(String mediaType) {
        return find("media.mediaType = ?1 and owner.publicProfile = true and owner.deletedAt is null and owner.status = 'ACTIVE'", mediaType).list();
    }

    public List<Exercise> findPublicExercises() {
        return find("owner.publicProfile = true and owner.deletedAt is null and owner.status = 'ACTIVE'").list();
    }

    public List<Exercise> searchByTitle(String title) {
        return find("LOWER(title) LIKE LOWER(?1) and owner.publicProfile = true and owner.deletedAt is null and owner.status = 'ACTIVE'", "%" + title + "%").list();
    }
}
