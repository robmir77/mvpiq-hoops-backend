package com.mvpiq.repositories;

import com.mvpiq.model.UserBlock;
import io.quarkus.hibernate.orm.panache.PanacheRepositoryBase;
import jakarta.enterprise.context.ApplicationScoped;

import java.util.List;
import java.util.UUID;

@ApplicationScoped
public class UserBlockRepository implements PanacheRepositoryBase<UserBlock, UUID> {
    public boolean existsBetween(UUID first, UUID second) {
        return count("(blocker.id = ?1 and blocked.id = ?2) or (blocker.id = ?2 and blocked.id = ?1)", first, second) > 0;
    }

    public List<UserBlock> findBlockedBy(UUID userId) {
        return find("blocker.id = ?1 order by createdAt desc", userId).list();
    }

    public UserBlock findBlock(UUID blockerId, UUID blockedId) {
        return find("blocker.id = ?1 and blocked.id = ?2", blockerId, blockedId).firstResult();
    }
}
