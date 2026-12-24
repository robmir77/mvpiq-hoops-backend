package com.mvpiq.repositories;

import com.mvpiq.model.Player;
import io.quarkus.hibernate.orm.panache.PanacheRepositoryBase;
import io.quarkus.panache.common.Parameters;
import jakarta.enterprise.context.ApplicationScoped;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@ApplicationScoped
public class PlayerRepository implements PanacheRepositoryBase<Player, UUID> {

    public Optional<Player> findByUserId(UUID userId) {
        return findByIdOptional(userId);
    }

    public List<Player> findByCountry(String country) {
        return list("country", country);
    }

    public List<Player> findByLevel(String level) {
        return list("level", level);
    }

    public List<Player> findByAgeRange(int minAge, int maxAge) {
        return list("approximateAge between ?1 and ?2", minAge, maxAge);
    }

    /** Returns only active player profiles explicitly made public by their owner. */
    public List<Player> searchPublicProfiles(String term, String level, String position, int limit) {
        StringBuilder query = new StringBuilder(
                "publicProfile = true and deletedAt is null and status = :status");
        Parameters parameters = Parameters.with("status", "ACTIVE");

        if (term != null && !term.isBlank()) {
            query.append(" and (lower(coalesce(displayName, '')) like :term"
                    + " or lower(coalesce(bio, '')) like :term"
                    + " or lower(coalesce(level, '')) like :term)");
            parameters.and("term", "%" + term.trim().toLowerCase(java.util.Locale.ROOT) + "%");
        }
        if (level != null && !level.isBlank()) {
            query.append(" and lower(level) = :level");
            parameters.and("level", level.trim().toLowerCase(java.util.Locale.ROOT));
        }
        if (position != null && !position.isBlank()) {
            query.append(" and preferredPosition is not null and lower(preferredPosition.code) = :position");
            parameters.and("position", position.trim().toLowerCase(java.util.Locale.ROOT));
        }
        return find(query.toString(), parameters).page(0, Math.max(1, Math.min(limit, 50))).list();
    }

    /** Resolves a player only when their public profile is currently visible. */
    public Optional<Player> findPublicProfile(UUID playerId) {
        return find("id = ?1 and publicProfile = true and deletedAt is null and status = ?2",
                playerId, "ACTIVE").firstResultOptional();
    }
}