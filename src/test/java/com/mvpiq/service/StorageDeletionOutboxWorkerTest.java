package com.mvpiq.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.mockito.Mockito.*;

class StorageDeletionOutboxWorkerTest {
    private StorageDeletionOutboxService outbox;
    private SupabaseStorageService storage;
    private StorageDeletionOutboxWorker worker;

    @BeforeEach
    void setUp() {
        outbox = mock(StorageDeletionOutboxService.class);
        storage = mock(SupabaseStorageService.class);
        worker = new StorageDeletionOutboxWorker();
        worker.outbox = outbox;
        worker.storage = storage;
        worker.enabled = true;
    }

    @Test
    void successfulStorageDeletionCompletesOutboxTask() {
        UUID id = UUID.randomUUID();
        when(outbox.claimDue(20)).thenReturn(List.of(
                new StorageDeletionOutboxService.Task(id, null, "private-videos", "owner/video.mp4", 1, 12)));

        worker.processDueDeletions();

        verify(storage).deleteVideo("owner/video.mp4", "private-videos");
        verify(outbox).markCompleted(id);
        verify(outbox, never()).markFailed(any(), anyInt(), anyInt(), anyString());
    }

    @Test
    void failedStorageDeletionSchedulesRetryOrDeadLetter() {
        UUID id = UUID.randomUUID();
        when(outbox.claimDue(20)).thenReturn(List.of(
                new StorageDeletionOutboxService.Task(id, null, "private-videos", "owner/video.mp4", 3, 12)));
        doThrow(new IllegalStateException("provider unavailable"))
                .when(storage).deleteVideo("owner/video.mp4", "private-videos");

        worker.processDueDeletions();

        verify(outbox).markFailed(id, 3, 12, "IllegalStateException");
        verify(outbox, never()).markCompleted(id);
    }
}
