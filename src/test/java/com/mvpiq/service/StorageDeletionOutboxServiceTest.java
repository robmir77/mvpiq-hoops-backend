package com.mvpiq.service;

import com.mvpiq.model.StorageDeletionOutbox;
import org.mockito.InOrder;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class StorageDeletionOutboxServiceTest {
    @Mock EntityManager entityManager;
    @InjectMocks StorageDeletionOutboxService service;

    @Test
    void accountRowsAreLockedBeforeOutboxClaimToSerializeLegalHolds() {
        UUID userId = UUID.randomUUID();
        jakarta.persistence.Query expiredLeaseQuery = mock(jakarta.persistence.Query.class);
        jakarta.persistence.Query accountLockQuery = mock(jakarta.persistence.Query.class);
        jakarta.persistence.Query claimQuery = mock(jakarta.persistence.Query.class);
        when(entityManager.createNativeQuery(contains("UPDATE storage_deletion_outbox SET status = CASE")))
                .thenReturn(expiredLeaseQuery);
        when(expiredLeaseQuery.executeUpdate()).thenReturn(0);
        when(entityManager.createNativeQuery(contains("SELECT u.id FROM users u WHERE EXISTS")))
                .thenReturn(accountLockQuery);
        when(accountLockQuery.setParameter(eq("batch_limit"), any())).thenReturn(accountLockQuery);
        when(accountLockQuery.getResultList()).thenReturn(java.util.Collections.singletonList(userId));
        when(entityManager.createNativeQuery(contains("WITH due AS (")))
                .thenReturn(claimQuery);
        when(claimQuery.setParameter(eq("batch_limit"), any())).thenReturn(claimQuery);
        when(claimQuery.getResultList()).thenReturn(java.util.Collections.emptyList());

        assertTrue(service.claimDue(20).isEmpty());

        InOrder order = inOrder(entityManager);
        order.verify(entityManager).createNativeQuery(contains("SELECT u.id FROM users u WHERE EXISTS"));
        order.verify(entityManager).createNativeQuery(contains("WITH due AS ("));
        verify(accountLockQuery).getResultList();
        verify(claimQuery).getResultList();
    }

    @Test
    void completedTaskScrubsObjectPathAndOwnershipMetadata() {
        UUID id = UUID.randomUUID();
        StorageDeletionOutbox item = new StorageDeletionOutbox();
        item.id = id;
        item.objectPath = "private/user-123/video.mp4";
        item.ownerUserId = UUID.randomUUID();
        item.sourceId = UUID.randomUUID();

        when(entityManager.find(StorageDeletionOutbox.class, id)).thenReturn(item);

        service.markCompleted(id);

        assertEquals("COMPLETED", item.status);
        assertTrue(item.objectPath.matches("deleted:sha256:[a-f0-9]{64}"));
        assertNull(item.ownerUserId);
        assertNull(item.sourceId);
        assertNull(item.lockedAt);
        assertNull(item.lastErrorCode);
        assertNotNull(item.completedAt);
    }

    @Test
    void completionIsIdempotentWhenTaskNoLongerExists() {
        UUID id = UUID.randomUUID();
        when(entityManager.find(StorageDeletionOutbox.class, id)).thenReturn(null);

        assertDoesNotThrow(() -> service.markCompleted(id));
        verify(entityManager).find(StorageDeletionOutbox.class, id);
    }
}
