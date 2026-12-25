package com.mvpiq.repositories;

import com.mvpiq.model.EmailActionToken;
import io.quarkus.hibernate.orm.panache.PanacheRepositoryBase;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;

import java.time.OffsetDateTime;
import java.util.UUID;

@ApplicationScoped
public class EmailActionTokenRepository implements PanacheRepositoryBase<EmailActionToken, UUID> {
    public EmailActionToken findValid(UUID userId, String purpose, OffsetDateTime now) {
        return find("user.id = ?1 and purpose = ?2 and consumedAt is null and expiresAt > ?3 order by createdAt desc",
                userId, purpose, now).firstResult();
    }

    @Transactional
    public void deleteOld(OffsetDateTime cutoff) {
        delete("expiresAt < ?1 or (consumedAt is not null and consumedAt < ?1)", cutoff);
    }

    @Transactional
    public void invalidateOpen(UUID userId, String purpose, OffsetDateTime now) {
        update("consumedAt = ?1 where user.id = ?2 and purpose = ?3 and consumedAt is null",
                now, userId, purpose);
    }
}
