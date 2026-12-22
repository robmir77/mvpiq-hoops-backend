package com.mvpiq.websocket;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mvpiq.dto.RealtimeStatsResponse;
import com.mvpiq.service.WorkoutService;
import io.quarkus.scheduler.Scheduled;
import jakarta.inject.Inject;
import jakarta.websocket.*;
import jakarta.websocket.server.PathParam;
import jakarta.websocket.server.ServerEndpoint;
import org.jboss.logging.Logger;

import java.security.Principal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

@ServerEndpoint("/api/workouts/live/{sessionId}")
public class WorkoutLiveSocket {

    private static final Logger LOGGER = Logger.getLogger(WorkoutLiveSocket.class.getName());

    private static final Map<String, Session>  sessions         = new ConcurrentHashMap<>();
    private static final Map<String, UUID>     sessionToUserMap = new ConcurrentHashMap<>();

    @Inject WorkoutService workoutService;
    @Inject ObjectMapper   objectMapper;

    @OnOpen
    public void onOpen(Session session, @PathParam("sessionId") String sessionId) {
        Principal principal = session.getUserPrincipal();
        if (principal == null) {
            closeRejected(session, "authentication required");
            return;
        }

        try {
            UUID userId = UUID.fromString(principal.getName());
            UUID workoutSessionId = UUID.fromString(sessionId);
            // Verify ownership before registering this live subscription.
            workoutService.getSession(workoutSessionId, userId);
            sessions.put(sessionId, session);
            sessionToUserMap.put(sessionId, userId);
            LOGGER.info("Authenticated workout WebSocket opened for session: " + sessionId);
        } catch (Exception e) {
            LOGGER.warn("Rejected workout WebSocket subscription for session " + sessionId, e);
            closeRejected(session, "session access denied");
        }
    }

    private void closeRejected(Session session, String reason) {
        try {
            session.close(new CloseReason(CloseReason.CloseCodes.VIOLATED_POLICY, reason));
        } catch (Exception ignored) {
            // Connection is already closing.
        }
    }

    @OnClose
    public void onClose(Session session, @PathParam("sessionId") String sessionId) {
        sessions.remove(sessionId, session);
        sessionToUserMap.remove(sessionId);
        LOGGER.info("WebSocket closed for session: " + sessionId);
    }

    @OnError
    public void onError(Session session, @PathParam("sessionId") String sessionId, Throwable error) {
        LOGGER.error("WebSocket error for session: " + sessionId, error);
        sessions.remove(sessionId);
        sessionToUserMap.remove(sessionId);
    }

    @OnMessage
    public void onMessage(String message, @PathParam("sessionId") String sessionId) {
        // Il FE può inviare ping o comandi; per ora solo logging
        LOGGER.debug("WebSocket message for session: " + sessionId + " — " + message);
    }

    // Broadcast stats ogni secondo a tutti i client connessi
    @Scheduled(every = "1s")
    public void broadcastStats() {
        for (Map.Entry<String, Session> entry : sessions.entrySet()) {
            String  sessionId  = entry.getKey();
            Session wsSession  = entry.getValue();

            if (!wsSession.isOpen()) continue;

            try {
                UUID userId = sessionToUserMap.get(sessionId);
                if (userId == null) continue;

                RealtimeStatsResponse stats = workoutService.getRealtimeStats(
                        UUID.fromString(sessionId), userId);

                String json = objectMapper.writeValueAsString(stats);
                wsSession.getAsyncRemote().sendText(json);

            } catch (Exception e) {
                LOGGER.error("Error broadcasting stats for session: " + sessionId, e);
            }
        }
    }

    // API pubblica per push manuale (usata da WorkoutService dopo ogni shot)
    public void pushStats(String sessionId, RealtimeStatsResponse stats) {
        Session wsSession = sessions.get(sessionId);
        if (wsSession == null || !wsSession.isOpen()) return;
        try {
            String json = objectMapper.writeValueAsString(stats);
            wsSession.getAsyncRemote().sendText(json);
        } catch (Exception e) {
            LOGGER.error("Error pushing stats for session: " + sessionId, e);
        }
    }
}
