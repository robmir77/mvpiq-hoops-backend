package com.mvpiq.repositories;

import com.mvpiq.model.Exercise;
import io.quarkus.hibernate.orm.panache.PanacheRepositoryBase;
import jakarta.enterprise.context.ApplicationScoped;

import java.util.List;
import java.util.UUID;

@ApplicationScoped
public class ExerciseRepository implements PanacheRepositoryBase<Exercise, UUID> {

    private static final String PUBLIC_CATALOG = "visibility = 'PUBLIC' and (owner is null or (owner.deletedAt is null and owner.status = 'ACTIVE'))";

    public List<Exercise> findByOwnerId(UUID ownerId) {
        return find("owner.id", ownerId).list();
    }

    public List<Exercise> findByCategory(String category) {
        return find("category = ?1 and " + PUBLIC_CATALOG, category).list();
    }

    public List<Exercise> findByDifficulty(String difficulty) {
        return find("difficulty = ?1 and " + PUBLIC_CATALOG, difficulty).list();
    }

    public List<Exercise> findByMediaType(String mediaType) {
        return find("media.mediaType = ?1 and " + PUBLIC_CATALOG, mediaType).list();
    }

    public List<Exercise> findPublicExercises() {
        return find(PUBLIC_CATALOG).list();
    }

    public List<Exercise> searchByTitle(String title) {
        return find("LOWER(title) LIKE LOWER(?1) and " + PUBLIC_CATALOG, "%" + title + "%").list();
    }
}
