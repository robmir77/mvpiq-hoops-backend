package com.mvpiq.resource;

import com.mvpiq.dto.MessageDTO;
import com.mvpiq.model.Message;
import com.mvpiq.repositories.MessageRepository;
import com.mvpiq.security.RoleBasedSecurityService;
import com.mvpiq.service.ConversationService;
import jakarta.annotation.security.RolesAllowed;
import jakarta.enterprise.context.RequestScoped;
import jakarta.inject.Inject;
import jakarta.ws.rs.*;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import java.util.List;
import java.util.UUID;

@Path("/api")
@RequestScoped
@RolesAllowed({"PLAYER", "TRAINER", "SCOUT", "CREATOR", "ADMIN"})
public class MessageResource {

    @Inject MessageRepository messageRepository;
    @Inject ConversationService conversationService;
    @Inject RoleBasedSecurityService securityService;

    @GET
    @Path("/messages/{userId}")
    @Produces(MediaType.APPLICATION_JSON)
    public Response getMessagesByUser(@PathParam("userId") UUID requestedUserId) {
        UUID userId = requireCurrentUser(requestedUserId);
        List<MessageDTO> messages = messageRepository.findByUserId(userId).stream()
                .map(MessageDTO::fromEntity).toList();
        return Response.ok(messages).build();
    }

    @POST
    @Path("/message")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    public Response sendMessage(MessageDTO dto) {
        UUID senderId = requireCurrentUser(null);
        if (dto == null || dto.getConversationId() == null || dto.getMessageText() == null
                || dto.getMessageText().isBlank()) {
            throw new BadRequestException("conversationId and messageText are required");
        }
        Message message = conversationService.sendMessage(dto.getConversationId(), senderId,
                dto.getMessageText(), dto.getMessageType(), dto.getMediaId());
        return Response.ok(MessageDTO.fromEntity(message)).build();
    }

    private UUID requireCurrentUser(UUID requestedUserId) {
        UUID currentUserId = securityService.getCurrentUserId();
        if (currentUserId == null) throw new NotAuthorizedException("Authentication required");
        if (requestedUserId != null && !requestedUserId.equals(currentUserId)) {
            throw new ForbiddenException("The supplied user ID does not match the authenticated account");
        }
        return currentUserId;
    }
}
