package com.mvpiq.service;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import jakarta.transaction.Transactional;
import jakarta.ws.rs.BadRequestException;
import jakarta.ws.rs.ForbiddenException;
import jakarta.ws.rs.NotFoundException;
import java.time.OffsetDateTime;
import java.util.UUID;

@ApplicationScoped
public class MatchSeasonRetentionService {
    @Inject EntityManager entityManager;

    @Transactional
    public void setSeasonEnd(UUID matchId, UUID adminId, OffsetDateTime seasonEndAt) {
        if (matchId == null || adminId == null || seasonEndAt == null) {
            throw new BadRequestException("Match ID, administrator and season end are required.");
        }
        long admins = ((Number) entityManager.createNativeQuery(
                "SELECT COUNT(*) FROM user_roles ur JOIN roles r ON r.id = ur.role_id " +
                "JOIN users u ON u.id = ur.user_id WHERE ur.user_id = :adminId " +
                "AND upper(r.code) = 'ADMIN' AND u.status = 'ACTIVE' AND u.deleted_at IS NULL")
                .setParameter("adminId", adminId).getSingleResult()).longValue();
        if (admins == 0) throw new ForbiddenException("An active administrator is required.");

        int updated = entityManager.createNativeQuery(
                "UPDATE team_matches SET season_end_at = :seasonEndAt, season_end_set_by = :adminId, " +
                "season_end_set_at = now(), updated_at = now() WHERE id = :matchId")
                .setParameter("seasonEndAt", seasonEndAt)
                .setParameter("adminId", adminId)
                .setParameter("matchId", matchId).executeUpdate();
        if (updated == 0) throw new NotFoundException("Match not found.");
    }
}
