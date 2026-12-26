package com.mvpiq.service;

import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.OffsetDateTime;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AccountErasureProcessorTest {
    @Mock EntityManager entityManager;
    @Mock SupabaseStorageService storageService;
    @Mock StorageDeletionOutboxService deletionOutbox;
    @InjectMocks AccountErasureProcessor processor;

    @Test
    void locksErasureRequestBeforeAccountAndChecksHoldBeforeInventory() {
        UUID requestId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        Query requestQuery = query("id", requestId, new Object[]{userId, false});
        Query accountQuery = query("userId", userId, new Object[]{"SUSPENDED", OffsetDateTime.now()});
        Query holdQuery = query("userId", userId, 1L);
        Query reviewUpdate = mock(Query.class);

        when(entityManager.createNativeQuery(contains("SELECT user_id, legal_hold FROM data_erasure_requests WHERE id = :id FOR UPDATE")))
                .thenReturn(requestQuery);
        when(entityManager.createNativeQuery(contains("SELECT status, deleted_at FROM users WHERE id = :userId FOR UPDATE")))
                .thenReturn(accountQuery);
        when(entityManager.createNativeQuery(contains("SELECT COUNT(*) FROM data_retention_holds WHERE user_id = :userId")))
                .thenReturn(holdQuery);
        when(entityManager.createNativeQuery(contains("UPDATE data_erasure_requests SET status = 'REVIEW_REQUIRED'")))
                .thenReturn(reviewUpdate);
        when(reviewUpdate.setParameter(eq("id"), any())).thenReturn(reviewUpdate);

        assertDoesNotThrow(() -> processor.process(requestId));

        InOrder order = inOrder(entityManager);
        order.verify(entityManager).createNativeQuery(contains("SELECT user_id, legal_hold FROM data_erasure_requests WHERE id = :id FOR UPDATE"));
        order.verify(entityManager).createNativeQuery(contains("SELECT status, deleted_at FROM users WHERE id = :userId FOR UPDATE"));
        order.verify(entityManager).createNativeQuery(contains("SELECT COUNT(*) FROM data_retention_holds WHERE user_id = :userId"));
        order.verify(entityManager).createNativeQuery(contains("UPDATE data_erasure_requests SET status = 'REVIEW_REQUIRED'"));
    }

    @Test
    void reconciliationCannotCompleteAnAccountErasureWithAnActiveHold() {
        Query holdReview = mock(Query.class);
        Query holdRelease = mock(Query.class);
        Query deadLetterReview = mock(Query.class);
        Query completion = mock(Query.class);

        when(entityManager.createNativeQuery(contains("WHERE r.status = 'PROCESSING' AND r.inventory_completed_at IS NOT NULL " +
                "AND (r.legal_hold = TRUE OR EXISTS (SELECT 1 FROM data_retention_holds h"))).thenReturn(holdReview);
        when(entityManager.createNativeQuery(contains("WHERE r.status = 'REVIEW_REQUIRED' AND r.review_reason_code = 'LEGAL_HOLD_ACTIVE'")))
                .thenReturn(holdRelease);
        when(entityManager.createNativeQuery(contains("review_reason_code = 'STORAGE_DELETION_DEAD_LETTER'")))
                .thenReturn(deadLetterReview);
        when(entityManager.createNativeQuery(contains("WHERE r.status = 'PROCESSING' AND r.inventory_completed_at IS NOT NULL " +
                "AND NOT (r.legal_hold = TRUE OR EXISTS (SELECT 1 FROM data_retention_holds h"))).thenReturn(completion);

        assertDoesNotThrow(() -> processor.reconcile());

        org.mockito.Mockito.verify(holdReview).executeUpdate();
        org.mockito.Mockito.verify(holdRelease).executeUpdate();
        org.mockito.Mockito.verify(deadLetterReview).executeUpdate();
        org.mockito.Mockito.verify(completion).executeUpdate();
    }

    private Query query(String parameter, Object value, Object result) {
        Query query = mock(Query.class);
        when(query.setParameter(eq(parameter), any())).thenReturn(query);
        when(query.getSingleResult()).thenReturn(result);
        return query;
    }
}
