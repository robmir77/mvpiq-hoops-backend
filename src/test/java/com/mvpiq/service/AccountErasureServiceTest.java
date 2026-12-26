package com.mvpiq.service;

import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import jakarta.ws.rs.ForbiddenException;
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
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AccountErasureServiceTest {
    @Mock EntityManager entityManager;
    @InjectMocks AccountErasureService service;

    @Test
    void manualReviewLocksTargetAndRejectsActiveLegalHoldBeforeCleanup() {
        UUID requestId = UUID.randomUUID();
        UUID targetUserId = UUID.randomUUID();
        UUID adminUserId = UUID.randomUUID();

        Query adminQuery = query("adminId", adminUserId, 1L,
                "SELECT COUNT(*) FROM user_roles");
        Query requestQuery = query("id", requestId,
                new Object[]{"REVIEW_REQUIRED", false, targetUserId, true},
                "SELECT status, legal_hold, user_id, manual_review_required");
        Query userLockQuery = query("id", targetUserId, targetUserId,
                "SELECT id FROM users WHERE id = :id FOR UPDATE");
        Query holdQuery = query("userId", targetUserId, 1L,
                "SELECT COUNT(*) FROM data_retention_holds");

        when(entityManager.createNativeQuery(contains("SELECT COUNT(*) FROM user_roles"))).thenReturn(adminQuery);
        when(entityManager.createNativeQuery(contains("SELECT status, legal_hold, user_id, manual_review_required")))
                .thenReturn(requestQuery);
        when(entityManager.createNativeQuery(contains("SELECT id FROM users WHERE id = :id FOR UPDATE")))
                .thenReturn(userLockQuery);
        when(entityManager.createNativeQuery(contains("SELECT COUNT(*) FROM data_retention_holds")))
                .thenReturn(holdQuery);

        assertThrows(ForbiddenException.class,
                () -> service.completeManualReview(requestId, adminUserId, "LEGAL_REVIEW_DONE"));

        InOrder order = inOrder(entityManager);
        order.verify(entityManager).createNativeQuery(contains("SELECT status, legal_hold, user_id, manual_review_required"));
        order.verify(entityManager).createNativeQuery(contains("SELECT id FROM users WHERE id = :id FOR UPDATE"));
        order.verify(entityManager).createNativeQuery(contains("SELECT COUNT(*) FROM data_retention_holds"));

        verify(entityManager, never()).createNativeQuery(startsWith("DELETE FROM player_cv"));
        verify(entityManager, never()).createNativeQuery(startsWith("DELETE FROM players"));
    }

    @Test
    void manualReviewRejectsUnresolvedPrivateAssetsBeforeCleanup() {
        UUID requestId = UUID.randomUUID();
        UUID targetUserId = UUID.randomUUID();
        UUID adminUserId = UUID.randomUUID();

        Query adminQuery = query("adminId", adminUserId, 1L,
                "SELECT COUNT(*) FROM user_roles");
        Query requestQuery = query("id", requestId,
                new Object[]{"REVIEW_REQUIRED", false, targetUserId, true},
                "SELECT status, legal_hold, user_id, manual_review_required");
        Query userLockQuery = query("id", targetUserId, targetUserId,
                "SELECT id FROM users WHERE id = :id FOR UPDATE");
        Query holdQuery = query("userId", targetUserId, 0L,
                "SELECT COUNT(*) FROM data_retention_holds");
        Query assetsQuery = query("userId", targetUserId, 1L,
                "SELECT (SELECT COUNT(*) FROM media_assets WHERE owner_id = :userId)");

        when(entityManager.createNativeQuery(contains("SELECT COUNT(*) FROM user_roles"))).thenReturn(adminQuery);
        when(entityManager.createNativeQuery(contains("SELECT status, legal_hold, user_id, manual_review_required")))
                .thenReturn(requestQuery);
        when(entityManager.createNativeQuery(contains("SELECT id FROM users WHERE id = :id FOR UPDATE")))
                .thenReturn(userLockQuery);
        when(entityManager.createNativeQuery(contains("SELECT COUNT(*) FROM data_retention_holds")))
                .thenReturn(holdQuery);
        when(entityManager.createNativeQuery(contains("SELECT (SELECT COUNT(*) FROM media_assets WHERE owner_id = :userId)")))
                .thenReturn(assetsQuery);

        WebApplicationException failure = assertThrows(WebApplicationException.class,
                () -> service.completeManualReview(requestId, adminUserId, "ASSET_REVIEW_PENDING"));
        assertEquals(409, failure.getResponse().getStatus());

        verify(entityManager, never()).createNativeQuery(startsWith("DELETE FROM player_cv"));
        verify(entityManager, never()).createNativeQuery(startsWith("DELETE FROM players"));
    }

    @Test
    void reviewQueueReturnsOnlyAggregatedPrivacySafeInventoryCounts() {
        UUID requestId = UUID.randomUUID();
        UUID targetUserId = UUID.randomUUID();
        Query listQuery = org.mockito.Mockito.mock(Query.class);
        Object[] row = new Object[]{requestId, targetUserId, "SHARED_OR_LEGAL_RECORDS_RETAINED",
                "2026-12-26T10:00:00Z", 2, false, true, 3L, 7L, 4L, 1L};
        when(entityManager.createNativeQuery(contains("AS unresolved_assets"))).thenReturn(listQuery);
        when(listQuery.getResultList()).thenReturn(java.util.Collections.singletonList(row));

        java.util.List<AccountErasureService.ErasureReviewItem> result = service.listReviewRequired();

        assertEquals(1, result.size());
        assertEquals(3L, result.get(0).unresolvedPrivateAssets());
        assertEquals(7L, result.get(0).retainedSharedRecords());
        assertEquals(4L, result.get(0).authoredMessages());
        assertEquals(1L, result.get(0).createdOrganizations());
        verify(entityManager).createNativeQuery(contains("FROM consent_records"));
        verify(entityManager).createNativeQuery(contains("FROM data_retention_holds"));
        verify(entityManager).createNativeQuery(contains("FROM admin_audit_log"));
    }

    @Test
    void manualReviewRejectsOutstandingStorageWorkBeforeAnyCleanupDelete() {
        UUID requestId = UUID.randomUUID();
        UUID targetUserId = UUID.randomUUID();
        UUID adminUserId = UUID.randomUUID();

        Query adminQuery = query("adminId", adminUserId, 1L, "SELECT COUNT(*) FROM user_roles");
        Query requestQuery = query("id", requestId,
                new Object[]{"REVIEW_REQUIRED", false, targetUserId, true},
                "SELECT status, legal_hold, user_id, manual_review_required");
        Query userLockQuery = query("id", targetUserId, targetUserId,
                "SELECT id FROM users WHERE id = :id FOR UPDATE");
        Query holdQuery = query("userId", targetUserId, 0L,
                "SELECT COUNT(*) FROM data_retention_holds");
        Query assetsQuery = query("userId", targetUserId, 0L,
                "SELECT (SELECT COUNT(*) FROM media_assets WHERE owner_id = :userId)");
        Query outboxQuery = query("id", requestId, 1L,
                "SELECT COUNT(*) FROM storage_deletion_outbox WHERE erasure_request_id = :id");

        when(entityManager.createNativeQuery(contains("SELECT COUNT(*) FROM user_roles"))).thenReturn(adminQuery);
        when(entityManager.createNativeQuery(contains("SELECT status, legal_hold, user_id, manual_review_required")))
                .thenReturn(requestQuery);
        when(entityManager.createNativeQuery(contains("SELECT id FROM users WHERE id = :id FOR UPDATE")))
                .thenReturn(userLockQuery);
        when(entityManager.createNativeQuery(contains("SELECT COUNT(*) FROM data_retention_holds")))
                .thenReturn(holdQuery);
        when(entityManager.createNativeQuery(contains("SELECT (SELECT COUNT(*) FROM media_assets WHERE owner_id = :userId)")))
                .thenReturn(assetsQuery);
        when(entityManager.createNativeQuery(contains("SELECT COUNT(*) FROM storage_deletion_outbox WHERE erasure_request_id = :id")))
                .thenReturn(outboxQuery);

        WebApplicationException failure = assertThrows(WebApplicationException.class,
                () -> service.completeManualReview(requestId, adminUserId, "STORAGE_WORK_PENDING"));
        assertEquals(409, failure.getResponse().getStatus());

        InOrder order = inOrder(entityManager);
        order.verify(entityManager).createNativeQuery(contains("SELECT COUNT(*) FROM storage_deletion_outbox"));
        verify(entityManager, never()).createNativeQuery(startsWith("DELETE FROM"));
    }

    private Query query(String parameterName, Object parameterValue, Object result, String sqlMarker) {
        Query query = org.mockito.Mockito.mock(Query.class);
        when(query.setParameter(eq(parameterName), any())).thenReturn(query);
        when(query.getSingleResult()).thenReturn(result);
        return query;
    }
}
