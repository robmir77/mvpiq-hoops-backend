package com.mvpiq.websocket;

import com.mvpiq.service.WorkoutService;
import jakarta.websocket.CloseReason;
import jakarta.websocket.Session;
import org.junit.jupiter.api.Test;

import java.security.Principal;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class WorkoutLiveSocketTest {
    @Test
    void rejectsConnectionWithoutAuthenticatedPrincipal() throws Exception {
        Session session = mock(Session.class);
        WorkoutLiveSocket socket = new WorkoutLiveSocket();
        when(session.getUserPrincipal()).thenReturn(null);

        socket.onOpen(session, UUID.randomUUID().toString());

        verify(session).close(argThat(reason ->
                reason.getCloseCode() == CloseReason.CloseCodes.VIOLATED_POLICY));
    }

    @Test
    void rejectsConnectionWhenPrincipalDoesNotOwnWorkout() throws Exception {
        Session session = mock(Session.class);
        WorkoutService service = mock(WorkoutService.class);
        WorkoutLiveSocket socket = new WorkoutLiveSocket();
        socket.workoutService = service;
        UUID userId = UUID.randomUUID();
        Principal principal = userId::toString;
        when(session.getUserPrincipal()).thenReturn(principal);
        doThrow(new jakarta.ws.rs.NotFoundException()).when(service)
                .getSession(any(UUID.class), eq(userId));

        socket.onOpen(session, UUID.randomUUID().toString());

        verify(service).getSession(any(UUID.class), eq(userId));
        verify(session).close(any(CloseReason.class));
    }
}
