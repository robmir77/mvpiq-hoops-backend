package com.mvpiq.resource;

import com.mvpiq.model.Conversation;
import com.mvpiq.model.Message;
import com.mvpiq.security.RoleBasedSecurityService;
import com.mvpiq.service.ConversationService;
import jakarta.ws.rs.NotFoundException;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ConversationResourceTest {
    @Test
    void conversationCannotBeReadByNonParticipant() {
        UUID userId = UUID.randomUUID();
        UUID conversationId = UUID.randomUUID();
        RoleBasedSecurityService security = mock(RoleBasedSecurityService.class);
        ConversationService service = mock(ConversationService.class);
        ConversationResource resource = new ConversationResource();
        resource.securityService = security;
        resource.conversationService = service;
        when(security.getCurrentUserId()).thenReturn(userId);
        when(service.isParticipant(userId, conversationId)).thenReturn(false);

        assertThrows(NotFoundException.class, () -> resource.getConversation(conversationId));
        verify(service, never()).getConversation(conversationId);
    }

    @Test
    void senderIsDerivedFromPrincipalAndMustBeParticipant() {
        UUID userId = UUID.randomUUID();
        UUID spoofedSender = UUID.randomUUID();
        UUID conversationId = UUID.randomUUID();
        RoleBasedSecurityService security = mock(RoleBasedSecurityService.class);
        ConversationService service = mock(ConversationService.class);
        ConversationResource resource = new ConversationResource();
        resource.securityService = security;
        resource.conversationService = service;
        when(security.getCurrentUserId()).thenReturn(userId);
        when(service.isParticipant(userId, conversationId)).thenReturn(true);
        when(service.sendMessage(conversationId, userId, "hi", "text", null)).thenReturn(mock(Message.class));

        resource.sendMessage(conversationId, Map.of(
                "senderId", spoofedSender.toString(), "content", "hi", "messageType", "text"));

        verify(service).sendMessage(conversationId, userId, "hi", "text", null);
    }
}
