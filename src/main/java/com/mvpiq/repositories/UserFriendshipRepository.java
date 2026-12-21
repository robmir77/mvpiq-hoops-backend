package com.mvpiq.repositories;

import com.mvpiq.model.UserFriendship;
import io.quarkus.hibernate.orm.panache.PanacheRepositoryBase;
import jakarta.enterprise.context.ApplicationScoped;

import java.util.List;
import java.util.UUID;

@ApplicationScoped
public class UserFriendshipRepository implements PanacheRepositoryBase<UserFriendship, UUID> {
    public UserFriendship findPair(UUID low, UUID high) {
        return find("userLow.id = ?1 and userHigh.id = ?2", low, high).firstResult();
    }

    public List<UserFriendship> findAcceptedFor(UUID userId) {
        return find("status = 'ACCEPTED' and (userLow.id = ?1 or userHigh.id = ?1) order by updatedAt desc", userId).list();
    }

    public List<UserFriendship> findIncoming(UUID userId) {
        return find("status = 'PENDING' and recipient.id = ?1 order by createdAt desc", userId).list();
    }

    public List<UserFriendship> findOutgoing(UUID userId) {
        return find("status = 'PENDING' and requester.id = ?1 order by createdAt desc", userId).list();
    }

    public List<UserFriendship> findActiveRelationsFor(UUID userId) {
        return find("(userLow.id = ?1 or userHigh.id = ?1) and status in ('PENDING', 'ACCEPTED')", userId).list();
    }
}
