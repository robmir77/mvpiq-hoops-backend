package com.mvpiq.service;

import com.mvpiq.model.User;
import com.mvpiq.model.UserFriendship;
import com.mvpiq.model.Conversation;
import com.mvpiq.model.ConversationParticipant;
import com.mvpiq.model.Message;
import com.mvpiq.repositories.ConversationParticipantRepository;
import com.mvpiq.repositories.ConversationRepository;
import com.mvpiq.repositories.MessageRepository;
import com.mvpiq.repositories.UserBlockRepository;
import com.mvpiq.repositories.UserFriendshipRepository;
import com.mvpiq.repositories.UserRepository;
import jakarta.ws.rs.ForbiddenException;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

class ConversationServiceTest {
    @Test
    void createsConversationOnlyWithAcceptedContacts() {
        UUID ownerId = UUID.randomUUID();
        UUID friendId = UUID.randomUUID();
        User owner = User.builder().id(ownerId).build();
        User friend = User.builder().id(friendId).build();
        UserRepository users = mock(UserRepository.class);
        UserFriendshipRepository friendships = mock(UserFriendshipRepository.class);
        UserBlockRepository blocks = mock(UserBlockRepository.class);
        ConversationService service = service(users, friendships, blocks);
        when(users.findById(ownerId)).thenReturn(owner);
        when(users.findById(friendId)).thenReturn(friend);
        when(blocks.existsBetween(ownerId, friendId)).thenReturn(false);
        UserFriendship accepted = new UserFriendship();
        accepted.setStatus("ACCEPTED");
        when(friendships.findPair(any(), any())).thenReturn(accepted);

        service.createConversation("Training", List.of(friendId), ownerId);

        verify(service.participantRepository, times(2)).persist(any(ConversationParticipant.class));
    }

    @Test
    void rejectsConversationWithNonFriend() {
        UUID ownerId = UUID.randomUUID();
        UUID strangerId = UUID.randomUUID();
        UserRepository users = mock(UserRepository.class);
        UserFriendshipRepository friendships = mock(UserFriendshipRepository.class);
        UserBlockRepository blocks = mock(UserBlockRepository.class);
        ConversationService service = service(users, friendships, blocks);
        when(users.findById(ownerId)).thenReturn(User.builder().id(ownerId).build());
        when(users.findById(strangerId)).thenReturn(User.builder().id(strangerId).build());
        when(blocks.existsBetween(ownerId, strangerId)).thenReturn(false);
        when(friendships.findPair(any(), any())).thenReturn(null);

        assertThrows(ForbiddenException.class,
                () -> service.createConversation("Training", List.of(strangerId), ownerId));
        verify(service.conversationRepository, never()).persist(any(Conversation.class));
    }

    @Test
    void rejectsConversationWithBlockedContactEvenIfFriendshipIsAccepted() {
        UUID ownerId = UUID.randomUUID();
        UUID friendId = UUID.randomUUID();
        UserRepository users = mock(UserRepository.class);
        UserFriendshipRepository friendships = mock(UserFriendshipRepository.class);
        UserBlockRepository blocks = mock(UserBlockRepository.class);
        ConversationService service = service(users, friendships, blocks);
        when(users.findById(ownerId)).thenReturn(User.builder().id(ownerId).build());
        when(users.findById(friendId)).thenReturn(User.builder().id(friendId).build());
        when(blocks.existsBetween(ownerId, friendId)).thenReturn(true);

        assertThrows(ForbiddenException.class,
                () -> service.createConversation("Training", List.of(friendId), ownerId));
        verify(service.conversationRepository, never()).persist(any(Conversation.class));
    }

    @Test
    void blocksMessagesWhenAnyTwoConversationMembersHaveBlockedEachOther() {
        UUID senderId = UUID.randomUUID();
        UUID firstMemberId = UUID.randomUUID();
        UUID secondMemberId = UUID.randomUUID();
        UUID conversationId = UUID.randomUUID();
        UserRepository users = mock(UserRepository.class);
        UserFriendshipRepository friendships = mock(UserFriendshipRepository.class);
        UserBlockRepository blocks = mock(UserBlockRepository.class);
        ConversationService service = service(users, friendships, blocks);
        when(service.conversationRepository.findById(conversationId)).thenReturn(new Conversation());
        when(service.participantRepository.existsByUserAndConversation(senderId, conversationId)).thenReturn(true);
        when(service.participantRepository.findByConversationId(conversationId)).thenReturn(List.of(
                participant(senderId), participant(firstMemberId), participant(secondMemberId)));
        when(blocks.existsBetween(senderId, firstMemberId)).thenReturn(false);
        when(blocks.existsBetween(senderId, secondMemberId)).thenReturn(false);
        when(blocks.existsBetween(firstMemberId, secondMemberId)).thenReturn(true);

        assertThrows(ForbiddenException.class,
                () -> service.sendMessage(conversationId, senderId, "hello", "text", null));
        verify(service.messageRepository, never()).persist(any(Message.class));
    }

    private ConversationParticipant participant(UUID userId) {
        ConversationParticipant participant = new ConversationParticipant();
        participant.setUser(User.builder().id(userId).build());
        return participant;
    }

    private ConversationService service(UserRepository users, UserFriendshipRepository friendships,
                                        UserBlockRepository blocks) {
        ConversationService service = new ConversationService();
        service.userRepository = users;
        service.friendshipRepository = friendships;
        service.blockRepository = blocks;
        service.conversationRepository = mock(ConversationRepository.class);
        service.participantRepository = mock(ConversationParticipantRepository.class);
        service.messageRepository = mock(MessageRepository.class);
        return service;
    }
}
