package com.mvpiq.service;

import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class StorageReconciliationServiceTest {

    @Test
    void unreferencedObjectsCreateReviewFindingsWithoutDeletingStorageOrDatabaseRows() {
        EntityManager entityManager = mock(EntityManager.class);
        Query knownPaths = mock(Query.class);
        Query pendingPaths = mock(Query.class);
        Query upsertFinding = mock(Query.class);
        Query existingFindings = mock(Query.class);

        when(entityManager.createNativeQuery(anyString()))
                .thenReturn(knownPaths, pendingPaths, upsertFinding, existingFindings);
        when(knownPaths.setParameter(anyString(), any())).thenReturn(knownPaths);
        when(pendingPaths.setParameter(anyString(), any())).thenReturn(pendingPaths);
        when(upsertFinding.setParameter(anyString(), any())).thenReturn(upsertFinding);
        when(existingFindings.setParameter(anyString(), any())).thenReturn(existingFindings);
        when(knownPaths.getResultList()).thenReturn(List.of());
        when(pendingPaths.getResultList()).thenReturn(List.of());
        when(upsertFinding.executeUpdate()).thenReturn(1);
        when(existingFindings.getResultList()).thenReturn(java.util.Collections.singletonList(new Object[]{
                java.util.UUID.randomUUID(), "orphan/avatar.png", "UNREFERENCED_OBJECT"}));

        StorageReconciliationService service = new StorageReconciliationService();
        service.entityManager = entityManager;

        int openFindings = service.recordBucketInventory(
                "profile-images", List.of("orphan/avatar.png"),
                "match-reports", "videos", "private-videos");

        assertEquals(1, openFindings);
        verify(upsertFinding).executeUpdate();

        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(entityManager, times(4)).createNativeQuery(sql.capture());
        for (String statement : sql.getAllValues()) {
            org.junit.jupiter.api.Assertions.assertFalse(
                    statement.stripLeading().toUpperCase().startsWith("DELETE"),
                    "Reconciliation must never delete rows or objects");
        }
        verifyNoMoreInteractions(entityManager);
    }
}
