package com.mvpiq.service;

import com.mvpiq.model.Conversation;
import com.mvpiq.model.ConversationParticipant;
import com.mvpiq.model.MediaAsset;
import com.mvpiq.model.Message;
import com.mvpiq.model.User;
import com.mvpiq.repositories.ConversationParticipantRepository;
import com.mvpiq.repositories.ConversationRepository;
import com.mvpiq.repositories.MessageRepository;
import com.mvpiq.repositories.UserRepository;
import com.mvpiq.repositories.UserFriendshipRepository;
import com.mvpiq.repositories.UserBlockRepository;
import com.mvpiq.model.UserFriendship;
import jakarta.ws.rs.ForbiddenException;
import jakarta.ws.rs.NotFoundException;
import java.util.LinkedHashSet;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import lombok.extern.slf4j.Slf4j;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Slf4j
@ApplicationScoped
public class ConversationService {

    @Inject
    ConversationRepository conversationRepository;

    @Inject
    ConversationParticipantRepository participantRepository;

    @Inject
    MessageRepository messageRepository;

    @Inject
    UserRepository userRepository;

    @Inject
    UserFriendshipRepository friendshipRepository;

    @Inject
    UserBlockRepository blockRepository;

    @Transactional
    public Conversation createConversation(String title, List<UUID> requestedParticipantIds, UUID creatorId) {
        if (creatorId == null) throw new ForbiddenException("Authentication required");
        if (requestedParticipantIds == null || requestedParticipantIds.isEmpty()) {
            throw new IllegalArgumentException("At least one participant is required");
        }
        LinkedHashSet<UUID> participantIds = new LinkedHashSet<>(requestedParticipantIds);
        participantIds.add(creatorId);
        if (participantIds.size() < 2) throw new IllegalArgumentException("A conversation requires at least two participants");

        for (UUID participantId : participantIds) {
            if (participantId == null || userRepository.findById(participantId) == null) {
                throw new NotFoundException("Conversation participant not found");
            }
            if (!creatorId.equals(participantId)) requireAcceptedContact(creatorId, participantId);
        }

        Conversation conversation = new Conversation();
        conversation.setTitle(title);
        conversation.setCreatedAt(OffsetDateTime.now());
        conversationRepository.persist(conversation);
        for (UUID userId : participantIds) {
            ConversationParticipant participant = new ConversationParticipant();
            participant.setConversation(conversation);
            participant.setUser(userRepository.findById(userId));
            participant.setJoinedAt(OffsetDateTime.now());
            participantRepository.persist(participant);
        }
        log.info("Conversation created with ID: {}", conversation.getId());
        return conversation;
    }

    private void requireAcceptedContact(UUID firstUserId, UUID secondUserId) {
        if (blockRepository.existsBetween(firstUserId, secondUserId)) {
            throw new ForbiddenException("A blocked user cannot participate in this conversation");
        }
        UUID low = firstUserId.compareTo(secondUserId) <= 0 ? firstUserId : secondUserId;
        UUID high = firstUserId.compareTo(secondUserId) <= 0 ? secondUserId : firstUserId;
        UserFriendship friendship = friendshipRepository.findPair(low, high);
        if (friendship == null || !"ACCEPTED".equalsIgnoreCase(friendship.getStatus())) {
            throw new ForbiddenException("Conversations are limited to accepted contacts");
        }
    }

    private void requireNoBlockedParticipants(UUID conversationId) {
        List<ConversationParticipant> participants = participantRepository.findByConversationId(conversationId);
        for (int i = 0; i < participants.size(); i++) {
            UUID firstId = participants.get(i).getUser().getId();
            for (int j = i + 1; j < participants.size(); j++) {
                UUID secondId = participants.get(j).getUser().getId();
                if (blockRepository.existsBetween(firstId, secondId)) {
                    throw new ForbiddenException("Messaging is unavailable because a participant is blocked");
                }
            }
        }
    }


    public boolean isParticipant(UUID userId, UUID conversationId) {
        return participantRepository.existsByUserAndConversation(userId, conversationId);
    }

    @Transactional
    public Message sendMessage(UUID conversationId, UUID senderId, String content, String messageType, UUID mediaId) {
        log.info("Sending message to conversation: {} from user: {}", conversationId, senderId);
        
        Conversation conversation = conversationRepository.findById(conversationId);
        if (conversation == null) {
            throw new IllegalArgumentException("Conversation not found: " + conversationId);
        }
        
        // Verify sender is participant
        boolean isParticipant = participantRepository.existsByUserAndConversation(senderId, conversationId);
        if (!isParticipant) {
            throw new ForbiddenException("User is not a participant in this conversation");
        }
        requireNoBlockedParticipants(conversationId);

        User sender = userRepository.findById(senderId);
        if (sender == null) {
            throw new IllegalArgumentException("Sender not found: " + senderId);
        }
        
        Message message = new Message();
        message.setConversation(conversation);
        message.setSender(sender);
        message.setContent(content);
        message.setMessageType(messageType != null ? messageType : "text");
        message.setCreatedAt(OffsetDateTime.now());
        
        if (mediaId != null) {
            messageRepository.getEntityManager().getReference(MediaAsset.class, mediaId);
            // Note: You would need to inject MediaAssetRepository and set the media
        }
        
        messageRepository.persist(message);
        log.info("Message sent with ID: {}", message.getId());
        return message;
    }

    public List<Conversation> getUserConversations(UUID userId) {
        return conversationRepository.findByParticipantId(userId);
    }

    public Optional<Conversation> getConversation(UUID conversationId) {
        Conversation conversation = conversationRepository.findById(conversationId);
        return Optional.ofNullable(conversation);
    }

    public List<Message> getConversationMessages(UUID conversationId) {
        return messageRepository.findByConversationIdOrderByCreatedAtAsc(conversationId);
    }

    public List<ConversationParticipant> getConversationParticipants(UUID conversationId) {
        return participantRepository.findByConversationId(conversationId);
    }

    @Transactional
    public void addParticipant(UUID conversationId, UUID userId, UUID invitedByUserId) {
        if (!isParticipant(invitedByUserId, conversationId)) {
            throw new ForbiddenException("Only a conversation participant may invite another user");
        }
        if (userId == null || userRepository.findById(userId) == null) throw new NotFoundException("User not found");
        requireAcceptedContact(invitedByUserId, userId);
        for (ConversationParticipant existing : participantRepository.findByConversationId(conversationId)) {
            if (blockRepository.existsBetween(existing.getUser().getId(), userId)) {
                throw new ForbiddenException("The invited user is blocked by an existing conversation participant");
            }
        }
        if (participantRepository.existsByUserAndConversation(userId, conversationId)) {
            throw new IllegalArgumentException("User is already a participant");
        }
        Conversation conversation = conversationRepository.findById(conversationId);
        if (conversation == null) throw new NotFoundException("Conversation not found");
        ConversationParticipant participant = new ConversationParticipant();
        participant.setConversation(conversation);
        participant.setUser(userRepository.findById(userId));
        participant.setJoinedAt(OffsetDateTime.now());
        participantRepository.persist(participant);
    }

    @Transactional
    public void removeParticipant(UUID conversationId, UUID userId) {
        log.info("Removing participant {} from conversation {}", userId, conversationId);
        
        ConversationParticipant participant = participantRepository.findByUserAndConversation(userId, conversationId);
        if (participant != null) {
            participantRepository.delete(participant);
        }
    }
}
