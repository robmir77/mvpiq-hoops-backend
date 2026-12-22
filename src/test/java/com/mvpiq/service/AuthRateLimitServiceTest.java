package com.mvpiq.service;

import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import jakarta.ws.rs.TooManyRequestsException;
import org.junit.jupiter.api.Test;
import java.sql.Timestamp;
import java.time.Instant;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class AuthRateLimitServiceTest {
    @Test
    void rejectsAttemptsWhenTheDatabaseReturnsAnActiveLockout() {
        EntityManager em = mock(EntityManager.class);
        Query query = mock(Query.class);
        when(em.createNativeQuery(anyString())).thenReturn(query);
        when(query.setParameter(anyString(), any())).thenReturn(query);
        when(query.getSingleResult()).thenReturn(Timestamp.from(Instant.now().plusSeconds(120)));
        AuthRateLimitService service = new AuthRateLimitService();
        service.entityManager = em;

        assertThrows(TooManyRequestsException.class,
                () -> service.check("login", "player@example.invalid", 10, 900));
    }

    @Test
    void permitsAttemptsWhenNoLockoutIsReturned() {
        EntityManager em = mock(EntityManager.class);
        Query query = mock(Query.class);
        when(em.createNativeQuery(anyString())).thenReturn(query);
        when(query.setParameter(anyString(), any())).thenReturn(query);
        when(query.getSingleResult()).thenReturn(null);
        AuthRateLimitService service = new AuthRateLimitService();
        service.entityManager = em;

        assertDoesNotThrow(() -> service.check("login", "player@example.invalid", 10, 900));
    }
}