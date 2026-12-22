package com.mvpiq.resource;

import com.mvpiq.dto.ApiResponse;
import com.mvpiq.dto.CreateConversationRequest;
import com.mvpiq.model.Conversation;
import com.mvpiq.model.Message;
import com.mvpiq.service.ConversationService;
import com.mvpiq.security.RoleBasedSecurityService;
import jakarta.annotation.security.RolesAllowed;
import jakarta.inject.Inject;
import jakarta.ws.rs.*;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import lombok.extern.slf4j.Slf4j;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

@Path("/api/conversations")
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
@Slf4j
@RolesAllowed({"PLAYER", "TRAINER", "SCOUT", "CREATOR", "ADMIN"})
public class ConversationResource {

    @Inject
    ConversationService conversationService;

    @Inject
    RoleBasedSecurityService securityService;

    // ─── CREATE CONVERSATION ─────────────────────────────────
    // Fix: usa DTO tipizzato — Map<String,Object> causava ClassCastException
    // perché Jackson deserializza le stringhe come List<String>, non List<UUID>
    @POST
    public Response createConversation(CreateConversationRequest request) {
        UUID currentUserId = requireCurrentUser();
        try {
            if (request.getParticipantIds() == null || request.getParticipantIds().isEmpty()) {
                return Response.status(Response.Status.BAD_REQUEST)
                        .entity(ApiResponse.error("participantIds is required"))
                        .build();
            }

            // Conversione sicura String → UUID
            List<UUID> participantUuids = request.getParticipantIds().stream()
                    .map(UUID::fromString)
                    .collect(Collectors.toList());

            if (!participantUuids.contains(currentUserId)) participantUuids.add(currentUserId);
            Conversation created = conversationService.createConversation(request.getTitle(), participantUuids, currentUserId);
            return Response.status(Response.Status.CREATED)
                    .entity(ApiResponse.success(created, "Conversation created successfully"))
                    .build();
        } catch (WebApplicationException e) {
            throw e;
        } catch (IllegalArgumentException e) {
            return Response.status(Response.Status.BAD_REQUEST)
                    .entity(ApiResponse.error("Invalid UUID in participantIds: " + e.getMessage()))
                    .build();
        } catch (Exception e) {
            log.error("Error creating conversation", e);
            return Response.status(Response.Status.BAD_REQUEST)
                    .entity(ApiResponse.error("Error creating conversation: " + e.getMessage()))
                    .build();
        }
    }

    // ─── SEND MESSAGE ─────────────────────────────────────────
    @POST
    @Path("/{id}/messages")
    public Response sendMessage(@PathParam("id") UUID id, Map<String, Object> messageRequest) {
        UUID currentUserId = requireCurrentUser();
                requireParticipant(id, currentUserId);
        try {
            UUID senderId = currentUserId;
            String content = (String) messageRequest.get("content");
            String messageType = (String) messageRequest.getOrDefault("messageType", "text");
            UUID mediaId = messageRequest.get("mediaId") != null
                    ? UUID.fromString(messageRequest.get("mediaId").toString())
                    : null;

            Message message = conversationService.sendMessage(id, senderId, content, messageType, mediaId);
            return Response.status(Response.Status.CREATED)
                    .entity(ApiResponse.success(message, "Message sent successfully"))
                    .build();
        } catch (WebApplicationException e) {
            throw e;
        } catch (Exception e) {
            log.error("Error sending message", e);
            return Response.status(Response.Status.BAD_REQUEST)
                    .entity(ApiResponse.error("Error sending message: " + e.getMessage()))
                    .build();
        }
    }

    // ─── GET CONVERSATION ─────────────────────────────────────
    @GET
    @Path("/{id}")
    public Response getConversation(@PathParam("id") UUID id) {
        UUID currentUserId = requireCurrentUser();
                requireParticipant(id, currentUserId);
        try {
            Optional<Conversation> conversation = conversationService.getConversation(id);
            if (conversation.isPresent()) {
                return Response.ok(ApiResponse.success(conversation.get(), "Conversation retrieved successfully")).build();
            }
            return Response.status(Response.Status.NOT_FOUND)
                    .entity(ApiResponse.error("Conversation not found"))
                    .build();
        } catch (Exception e) {
            log.error("Error retrieving conversation", e);
            return Response.status(Response.Status.INTERNAL_SERVER_ERROR)
                    .entity(ApiResponse.error("Error retrieving conversation: " + e.getMessage()))
                    .build();
        }
    }

    // ─── GET MESSAGES ─────────────────────────────────────────
    @GET
    @Path("/{id}/messages")
    public Response getConversationMessages(@PathParam("id") UUID id) {
        UUID currentUserId = requireCurrentUser();
                requireParticipant(id, currentUserId);
        try {
            List<Message> messages = conversationService.getConversationMessages(id);
            return Response.ok(ApiResponse.success(messages, "Messages retrieved successfully")).build();
        } catch (Exception e) {
            log.error("Error retrieving messages", e);
            return Response.status(Response.Status.INTERNAL_SERVER_ERROR)
                    .entity(ApiResponse.error("Error retrieving messages: " + e.getMessage()))
                    .build();
        }
    }

    // ─── GET PARTICIPANTS ─────────────────────────────────────
    @GET
    @Path("/{id}/participants")
    public Response getConversationParticipants(@PathParam("id") UUID id) {
        UUID currentUserId = requireCurrentUser();
                requireParticipant(id, currentUserId);
        try {
            List<?> participants = conversationService.getConversationParticipants(id);
            return Response.ok(ApiResponse.success(participants, "Participants retrieved successfully")).build();
        } catch (Exception e) {
            log.error("Error retrieving participants", e);
            return Response.status(Response.Status.INTERNAL_SERVER_ERROR)
                    .entity(ApiResponse.error("Error retrieving participants: " + e.getMessage()))
                    .build();
        }
    }

    // ─── GET USER CONVERSATIONS ───────────────────────────────
    @GET
    @Path("/user/{userId}")
    public Response getUserConversations(@PathParam("userId") UUID userId) {
        UUID currentUserId = requireCurrentUser();
                if (!currentUserId.equals(userId)) throw new ForbiddenException("You can only view your own conversations");
        try {
            List<Conversation> conversations = conversationService.getUserConversations(userId);
            return Response.ok(ApiResponse.success(conversations, "User conversations retrieved successfully")).build();
        } catch (Exception e) {
            log.error("Error retrieving user conversations", e);
            return Response.status(Response.Status.INTERNAL_SERVER_ERROR)
                    .entity(ApiResponse.error("Error retrieving conversations: " + e.getMessage()))
                    .build();
        }
    }

    // ─── MARK AS READ ─────────────────────────────────────────
    @PUT
    @Path("/{id}/read")
    public Response markAsRead(@PathParam("id") UUID id) {
        UUID currentUserId = requireCurrentUser();
                requireParticipant(id, currentUserId);
        // Il FE chiama questo endpoint ma non era implementato → 405
        // Per ora è un no-op che restituisce 200 — può essere implementato con un campo read_at
        return Response.ok(ApiResponse.success("Messages marked as read")).build();
    }

    // ─── ADD PARTICIPANT ──────────────────────────────────────
    @POST
    @Path("/{id}/participants")
    public Response addParticipant(@PathParam("id") UUID conversationId, Map<String, Object> request) {
        UUID currentUserId = requireCurrentUser();
                requireParticipant(conversationId, currentUserId);
        try {
            UUID userId = UUID.fromString(request.get("userId").toString());
            conversationService.addParticipant(conversationId, userId, currentUserId);
            return Response.ok(ApiResponse.success("Participant added successfully")).build();
        } catch (WebApplicationException e) {
            throw e;
        } catch (Exception e) {
            log.error("Error adding participant", e);
            return Response.status(Response.Status.BAD_REQUEST)
                    .entity(ApiResponse.error("Error adding participant: " + e.getMessage()))
                    .build();
        }
    }

    // ─── REMOVE PARTICIPANT ───────────────────────────────────
    @DELETE
    @Path("/{id}/participants/{userId}")
    public Response removeParticipant(@PathParam("id") UUID conversationId,
                                       @PathParam("userId") UUID userId) {
        UUID currentUserId = requireCurrentUser();
                requireParticipant(conversationId, currentUserId);
                if (!currentUserId.equals(userId)) throw new ForbiddenException("You can only remove yourself from a conversation");
        try {
            conversationService.removeParticipant(conversationId, userId);
            return Response.ok(ApiResponse.success("Participant removed successfully")).build();
        } catch (Exception e) {
            log.error("Error removing participant", e);
            return Response.status(Response.Status.BAD_REQUEST)
                    .entity(ApiResponse.error("Error removing participant: " + e.getMessage()))
                    .build();
        }
    }

    private UUID requireCurrentUser() {
        UUID currentUserId = securityService.getCurrentUserId();
        if (currentUserId == null) throw new NotAuthorizedException("Authentication required");
        return currentUserId;
    }

    private void requireParticipant(UUID conversationId, UUID userId) {
        if (!conversationService.isParticipant(userId, conversationId)) {
            throw new NotFoundException("Conversation not found");
        }
    }
}
