package com.mvpiq.service;

import com.mvpiq.model.StorageDeletionOutbox;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class StorageDeletionOutboxServiceTest {
    @Mock EntityManager entityManager;
    @InjectMocks StorageDeletionOutboxService service;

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
