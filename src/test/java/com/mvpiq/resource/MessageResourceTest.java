package com.mvpiq.resource;

import com.mvpiq.dto.MessageDTO;
import com.mvpiq.model.Message;
import com.mvpiq.repositories.MessageRepository;
import com.mvpiq.security.RoleBasedSecurityService;
import com.mvpiq.service.ConversationService;
import jakarta.ws.rs.ForbiddenException;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

class MessageResourceTest {
    @Test
    void rejectsReadingAnotherUsersMessages() {
        UUID current = UUID.randomUUID();
        UUID other = UUID.randomUUID();
        RoleBasedSecurityService security = mock(RoleBasedSecurityService.class);
        MessageRepository repository = mock(MessageRepository.class);
        ConversationService conversations = mock(ConversationService.class);
        MessageResource resource = new MessageResource();
        resource.securityService = security;
        resource.messageRepository = repository;
        resource.conversationService = conversations;
        when(security.getCurrentUserId()).thenReturn(current);

        assertThrows(ForbiddenException.class, () -> resource.getMessagesByUser(other));
        verifyNoInteractions(repository);
    }

    @Test
    void derivesSenderFromPrincipalInsteadOfDto() {
        UUID current = UUID.randomUUID();
        UUID spoofed = UUID.randomUUID();
        UUID conversationId = UUID.randomUUID();
        RoleBasedSecurityService security = mock(RoleBasedSecurityService.class);
        MessageRepository repository = mock(MessageRepository.class);
        ConversationService conversations = mock(ConversationService.class);
        MessageResource resource = new MessageResource();
        resource.securityService = security;
        resource.messageRepository = repository;
        resource.conversationService = conversations;
        when(security.getCurrentUserId()).thenReturn(current);
        when(conversations.sendMessage(conversationId, current, "hello", "text", null))
                .thenReturn(mock(Message.class));

        MessageDTO dto = MessageDTO.builder().conversationId(conversationId).senderId(spoofed)
                .messageText("hello").messageType("text").build();
        resource.sendMessage(dto);

        verify(conversations).sendMessage(conversationId, current, "hello", "text", null);
    }
}
