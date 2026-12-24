package com.mvpiq.service;

import com.mvpiq.dto.CreateFriendRequestDTO;
import com.mvpiq.dto.FriendRequestDTO;
import com.mvpiq.dto.FriendUserDTO;
import com.mvpiq.enums.NotificationType;
import com.mvpiq.model.User;
import com.mvpiq.model.UserBlock;
import com.mvpiq.model.UserFriendship;
import com.mvpiq.repositories.UserBlockRepository;
import com.mvpiq.repositories.UserFriendshipRepository;
import com.mvpiq.repositories.UserRepository;
import com.mvpiq.service.notification.NotificationService;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import jakarta.ws.rs.BadRequestException;
import jakarta.ws.rs.ForbiddenException;
import jakarta.ws.rs.NotFoundException;

import java.time.OffsetDateTime;
import java.util.*;
import java.util.stream.Collectors;

@ApplicationScoped
@Transactional
public class FriendshipService {
    @Inject UserRepository users;
    @Inject UserFriendshipRepository friendships;
    @Inject UserBlockRepository blocks;
    @Inject NotificationService notifications;

    public List<FriendUserDTO> getFriends(UUID userId) {
        requireUser(userId);
        return friendships.findAcceptedFor(userId).stream()
                .map(f -> toUser(other(f, userId), "ACCEPTED", f.getAcceptedAt()))
                .sorted(Comparator.comparing(FriendUserDTO::getDisplayName, Comparator.nullsLast(String.CASE_INSENSITIVE_ORDER)))
                .collect(Collectors.toList());
    }

    public List<FriendRequestDTO> getIncoming(UUID userId) {
        requireUser(userId);
        return friendships.findIncoming(userId).stream()
                .map(f -> toRequest(f, f.getRequester()))
                .collect(Collectors.toList());
    }

    public List<FriendRequestDTO> getOutgoing(UUID userId) {
        requireUser(userId);
        return friendships.findOutgoing(userId).stream()
                .map(f -> toRequest(f, f.getRecipient()))
                .collect(Collectors.toList());
    }

    public List<FriendUserDTO> getBlocked(UUID userId) {
        requireUser(userId);
        return blocks.findBlockedBy(userId).stream()
                .map(b -> toUser(b.getBlocked(), "BLOCKED", b.getCreatedAt()))
                .collect(Collectors.toList());
    }

    public List<FriendUserDTO> discover(UUID userId, String query) {
        requireUser(userId);
        String normalized = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        if (!normalized.isEmpty() && normalized.length() < 2) {
            throw new BadRequestException("Search query must contain at least 2 characters");
        }
        List<UserFriendship> relations = friendships.findActiveRelationsFor(userId);
        Set<UUID> related = new HashSet<>();
        for (UserFriendship f : relations) {
            related.add(f.getUserLow().getId());
            related.add(f.getUserHigh().getId());
        }
        Set<UUID> blocked = new HashSet<>();
        for (UserBlock b : blocks.findBlockedBy(userId)) blocked.add(b.getBlocked().getId());

        String jpql = "deletedAt is null and status = 'ACTIVE' and publicProfile = true and id <> ?1";
        List<User> candidates;
        if (normalized.isEmpty()) {
            candidates = users.find(jpql, userId).page(0, 30).list();
        } else {
            String pattern = "%" + normalized + "%";
            candidates = users.find(jpql + " and (lower(username) like ?2 or lower(displayName) like ?2)", userId, pattern)
                    .page(0, 30).list();
        }
        return candidates.stream()
                .filter(u -> !related.contains(u.getId()) && !blocked.contains(u.getId()))
                .filter(u -> !blocks.existsBetween(userId, u.getId()))
                .map(u -> toUser(u, "NONE", null))
                .collect(Collectors.toList());
    }

    public FriendRequestDTO sendRequest(UUID requesterId, UUID targetId) {
        User requester = requireUser(requesterId);
        User recipient = requireUser(targetId);
        if (requesterId.equals(targetId)) throw new BadRequestException("You cannot add yourself");
        // Do not allow direct-ID requests to bypass the public-profile discovery policy.
        // Return the same response as a missing user to avoid disclosing private accounts.
        if (!Boolean.TRUE.equals(recipient.getPublicProfile())) {
            throw new NotFoundException("User not found");
        }
        if (blocks.existsBetween(requesterId, targetId)) throw new ForbiddenException("Friend request is not allowed");

        UUID low = lower(requesterId, targetId);
        UUID high = higher(requesterId, targetId);
        UserFriendship friendship = friendships.findPair(low, high);
        if (friendship == null) {
            friendship = new UserFriendship();
            friendship.setUserLow(users.findById(low));
            friendship.setUserHigh(users.findById(high));
            friendship.setRequester(requester);
            friendship.setRecipient(recipient);
            friendship.setStatus("PENDING");
            friendships.persist(friendship);
            sendRequestNotification(recipient, requester);
            return toRequest(friendship, recipient);
        }
        if ("ACCEPTED".equals(friendship.getStatus())) {
            throw new BadRequestException("You are already friends");
        }
        if ("PENDING".equals(friendship.getStatus())) {
            if (friendship.getRequester().getId().equals(requesterId)) return toRequest(friendship, recipient);
            // Reciprocal requests are accepted immediately.
            friendship.setStatus("ACCEPTED");
            friendship.setAcceptedAt(OffsetDateTime.now());
            notifications.createNotification(recipient.getId(), "Richiesta di amicizia accettata",
                    displayName(requester) + " ha accettato la tua richiesta.",
                    NotificationType.FRIEND_REQUEST_ACCEPTED,
                    Map.of("type", "FRIEND_REQUEST_ACCEPTED", "friendId", requester.getId().toString()));
            return toRequest(friendship, recipient);
        }
        friendship.setRequester(requester);
        friendship.setRecipient(recipient);
        friendship.setStatus("PENDING");
        friendship.setAcceptedAt(null);
        friendship.setCreatedAt(OffsetDateTime.now());
        sendRequestNotification(recipient, requester);
        return toRequest(friendship, recipient);
    }

    public void accept(UUID recipientId, UUID requesterId) {
        UserFriendship friendship = findPairOr404(recipientId, requesterId);
        if (!"PENDING".equals(friendship.getStatus()) || !friendship.getRecipient().getId().equals(recipientId)) {
            throw new BadRequestException("Friend request is no longer available");
        }
        friendship.setStatus("ACCEPTED");
        friendship.setAcceptedAt(OffsetDateTime.now());
        User recipient = friendship.getRecipient();
        notifications.createNotification(friendship.getRequester().getId(), "Richiesta di amicizia accettata",
                displayName(recipient) + " ha accettato la tua richiesta.",
                NotificationType.FRIEND_REQUEST_ACCEPTED,
                Map.of("type", "FRIEND_REQUEST_ACCEPTED", "friendId", recipientId.toString()));
    }

    public void decline(UUID recipientId, UUID requesterId) {
        UserFriendship friendship = findPairOr404(recipientId, requesterId);
        if (!"PENDING".equals(friendship.getStatus()) || !friendship.getRecipient().getId().equals(recipientId)) {
            throw new BadRequestException("Friend request is no longer available");
        }
        friendship.setStatus("DECLINED");
    }

    public void cancelRequest(UUID requesterId, UUID recipientId) {
        UserFriendship friendship = findPairOr404(requesterId, recipientId);
        if (!"PENDING".equals(friendship.getStatus()) || !friendship.getRequester().getId().equals(requesterId)) {
            throw new BadRequestException("Only the sender can cancel a pending request");
        }
        friendships.delete(friendship);
    }

    public void removeFriend(UUID userId, UUID friendId) {
        UserFriendship friendship = findPairOr404(userId, friendId);
        if (!"ACCEPTED".equals(friendship.getStatus())) throw new NotFoundException("Friendship not found");
        friendships.delete(friendship);
    }

    public void block(UUID blockerId, UUID blockedId) {
        User blocker = requireUser(blockerId);
        User blocked = requireUser(blockedId);
        if (blockerId.equals(blockedId)) throw new BadRequestException("You cannot block yourself");
        if (blocks.findBlock(blockerId, blockedId) == null) {
            UserBlock block = new UserBlock();
            block.setBlocker(blocker);
            block.setBlocked(blocked);
            blocks.persist(block);
        }
        UUID low = lower(blockerId, blockedId);
        UUID high = higher(blockerId, blockedId);
        UserFriendship friendship = friendships.findPair(low, high);
        if (friendship != null) friendships.delete(friendship);
    }

    public void unblock(UUID blockerId, UUID blockedId) {
        UserBlock block = blocks.findBlock(blockerId, blockedId);
        if (block != null) blocks.delete(block);
    }

    private UserFriendship findPairOr404(UUID first, UUID second) {
        UserFriendship f = friendships.findPair(lower(first, second), higher(first, second));
        if (f == null) throw new NotFoundException("Friendship or request not found");
        return f;
    }

    private User requireUser(UUID id) {
        if (id == null) throw new BadRequestException("User id is required");
        User user = users.findById(id);
        if (user == null || user.getDeletedAt() != null || !"ACTIVE".equals(user.getStatus())) {
            throw new NotFoundException("User not found");
        }
        return user;
    }

    private User other(UserFriendship friendship, UUID userId) {
        return friendship.getUserLow().getId().equals(userId) ? friendship.getUserHigh() : friendship.getUserLow();
    }

    private FriendUserDTO toUser(User user, String relationship, OffsetDateTime since) {
        return FriendUserDTO.builder().id(user.getId()).username(user.getUsername())
                .displayName(user.getDisplayName()).avatarUrl(user.getAvatarUrl()).bio(user.getBio())
                .publicProfile(Boolean.TRUE.equals(user.getPublicProfile()))
                .relationshipStatus(relationship).since(since).build();
    }

    private FriendRequestDTO toRequest(UserFriendship friendship, User person) {
        return FriendRequestDTO.builder().requestId(friendship.getId()).userId(person.getId())
                .username(person.getUsername()).displayName(person.getDisplayName())
                .avatarUrl(person.getAvatarUrl()).createdAt(friendship.getCreatedAt()).build();
    }

    private void sendRequestNotification(User recipient, User requester) {
        notifications.createNotification(recipient.getId(), "Nuova richiesta di amicizia",
                displayName(requester) + " vuole aggiungerti ai suoi amici.",
                NotificationType.FRIEND_REQUEST,
                Map.of("type", "FRIEND_REQUEST", "friendId", requester.getId().toString()));
    }

    private String displayName(User user) {
        return user.getDisplayName() == null || user.getDisplayName().isBlank() ? user.getUsername() : user.getDisplayName();
    }

    private UUID lower(UUID a, UUID b) { return a.toString().compareTo(b.toString()) < 0 ? a : b; }
    private UUID higher(UUID a, UUID b) { return a.toString().compareTo(b.toString()) < 0 ? b : a; }
}
