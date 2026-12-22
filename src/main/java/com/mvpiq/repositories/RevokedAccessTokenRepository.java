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
    public void deleteExpired(OffsetDateTime now) {
        delete("expiresAt <= ?1", now);
    }
}