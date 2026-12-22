package com.mvpiq.repositories;

import com.mvpiq.model.RevokedAccessToken;
import io.quarkus.hibernate.orm.panache.PanacheRepositoryBase;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;
import java.time.OffsetDateTime;

@ApplicationScoped
public class RevokedAccessTokenRepository implements PanacheRepositoryBase<RevokedAccessToken, String> {
    public boolean existsByJti(String jti) {
        return jti != null && findByIdOptional(jti).isPresent();
    }
    @Transactional
    public void revoke(String jti, java.util.UUID userId, OffsetDateTime expiresAt, OffsetDateTime createdAt) {
        getEntityManager().createNativeQuery("""
                INSERT INTO auth_revoked_tokens (jti, user_id, expires_at, created_at)
                VALUES (:jti, :userId, :expiresAt, :createdAt)
                ON CONFLICT (jti) DO NOTHING
                """)
                .setParameter("jti", jti)
                .setParameter("userId", userId)
                .setParameter("expiresAt", expiresAt)
                .setParameter("createdAt", createdAt)
                .executeUpdate();
    }

    @Transactional
    public void deleteExpired(OffsetDateTime now) {
        delete("expiresAt <= ?1", now);
    }
}