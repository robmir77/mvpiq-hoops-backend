package com.mvpiq.service;

import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import jakarta.ws.rs.WebApplicationException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DataRetentionHoldServiceTest {
    @Mock EntityManager entityManager;
    @InjectMocks DataRetentionHoldService service;

    @Test
    void refusesHoldAfterRetentionStorageDeletionHasStarted() {
        UUID userId = UUID.randomUUID();
        UUID adminId = UUID.randomUUID();
        UUID requestId = UUID.randomUUID();
        Query adminQuery = query("adminId", adminId, 1L);
        Query activeRequestsQuery = mock(Query.class);
        Query requestLockQuery = mock(Query.class);
        Query userLockQuery = query("id", userId, userId);
        Query outboxQuery = query("userId", userId, 1L);

        when(entityManager.createNativeQuery(contains("SELECT COUNT(*) FROM user_roles"))).thenReturn(adminQuery);
        when(entityManager.createNativeQuery(contains("SELECT id FROM data_erasure_requests WHERE user_id = :userId")))
                .thenReturn(activeRequestsQuery);
        when(activeRequestsQuery.setParameter(eq("userId"), any())).thenReturn(activeRequestsQuery);
        when(activeRequestsQuery.getResultList()).thenReturn(java.util.Collections.singletonList(requestId));
        when(entityManager.createNativeQuery(contains("SELECT id FROM data_erasure_requests WHERE id = :requestId")))
                .thenReturn(requestLockQuery);
        when(requestLockQuery.setParameter(eq("requestId"), any())).thenReturn(requestLockQuery);
        when(requestLockQuery.setParameter(eq("userId"), any())).thenReturn(requestLockQuery);
        when(requestLockQuery.getResultList()).thenReturn(java.util.Collections.emptyList());
        when(entityManager.createNativeQuery(contains("SELECT id FROM users WHERE id = :id AND deleted_at IS NULL FOR UPDATE")))
                .thenReturn(userLockQuery);
        when(entityManager.createNativeQuery(contains("SELECT COUNT(*) FROM storage_deletion_outbox o")))
                .thenReturn(outboxQuery);

        WebApplicationException failure = assertThrows(WebApplicationException.class,
                () -> service.createHold(userId, "LEGAL_REVIEW", null, adminId));
        assertEquals(409, failure.getResponse().getStatus());

        InOrder order = inOrder(entityManager);
        order.verify(entityManager).createNativeQuery(contains("SELECT id FROM data_erasure_requests WHERE user_id = :userId"));
        order.verify(entityManager).createNativeQuery(contains("SELECT id FROM data_erasure_requests WHERE id = :requestId"));
        order.verify(entityManager).createNativeQuery(contains("SELECT id FROM users WHERE id = :id AND deleted_at IS NULL FOR UPDATE"));
        order.verify(entityManager).createNativeQuery(contains("SELECT COUNT(*) FROM storage_deletion_outbox o"));
        verify(entityManager).createNativeQuery(argThat(sql ->
                sql.startsWith("SELECT (SELECT COUNT(*)")
                        && sql.contains("team_match_reports") && sql.contains("MATCH_REPORT:") && sql.contains("TEAM_MATCH_REPORT_ATTACHMENT")));
        verify(entityManager, never()).createNativeQuery(contains("INSERT INTO data_retention_holds"));
    }

    private Query query(String parameter, Object value, Object result) {
        Query query = mock(Query.class);
        when(query.setParameter(eq(parameter), any())).thenReturn(query);
        when(query.getSingleResult()).thenReturn(result);
        return query;
    }
}
