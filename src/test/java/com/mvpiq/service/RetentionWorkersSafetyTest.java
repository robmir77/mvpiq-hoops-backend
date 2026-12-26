package com.mvpiq.service;

import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class RetentionWorkersSafetyTest {

    @Test
    void consentRetentionIsDisabledByDefault() {
        EntityManager entityManager = mock(EntityManager.class);
        ConsentEvidenceRetentionWorker worker = new ConsentEvidenceRetentionWorker();
        worker.entityManager = entityManager;

        assertDoesNotThrow(worker::archiveExpiredConsentEvidence);
        verifyNoInteractions(entityManager);
    }

    @Test
    void matchReportRetentionIsDisabledByDefault() {
        EntityManager entityManager = mock(EntityManager.class);
        MatchReportRetentionWorker worker = new MatchReportRetentionWorker();
        worker.entityManager = entityManager;

        assertDoesNotThrow(worker::deleteExpiredReportAttachments);
        verifyNoInteractions(entityManager);
    }

    @Test
    void storageReconciliationIsDisabledByDefault() {
        SupabaseStorageService storage = mock(SupabaseStorageService.class);
        StorageReconciliationService reconciliation = mock(StorageReconciliationService.class);
        StorageReconciliationWorker worker = new StorageReconciliationWorker();
        worker.storage = storage;
        worker.reconciliation = reconciliation;

        assertDoesNotThrow(worker::reconcileStorageAndDatabase);
        verifyNoInteractions(storage, reconciliation);
    }

    @Test
    void matchReportRetentionLocksActorsBeforeEvaluatingHoldsAndQueueingDeletion() {
        EntityManager entityManager = mock(EntityManager.class);
        Query lockQuery = mock(Query.class);
        Query retentionQuery = mock(Query.class);
        when(entityManager.createNativeQuery(anyString())).thenReturn(lockQuery, retentionQuery);
        when(lockQuery.getResultList()).thenReturn(List.of());
        when(retentionQuery.setParameter(eq("bucket"), anyString())).thenReturn(retentionQuery);
        when(retentionQuery.executeUpdate()).thenReturn(0);

        MatchReportRetentionWorker worker = new MatchReportRetentionWorker();
        worker.entityManager = entityManager;
        worker.matchReportsBucket = "match-reports";
        worker.enabled = true;

        worker.deleteExpiredReportAttachments();

        verify(entityManager, times(2)).createNativeQuery(anyString());
        verify(lockQuery).getResultList();
        verify(retentionQuery).setParameter(eq("bucket"), anyString());
        verify(retentionQuery).executeUpdate();
    }

    @Test
    void consentRetentionInvokesOnlyTheDatabaseArchiveFunctionWhenEnabled() {
        EntityManager entityManager = mock(EntityManager.class);
        Query archiveQuery = mock(Query.class);
        when(entityManager.createNativeQuery("SELECT public.archive_expired_consent_records(now(), 250)"))
                .thenReturn(archiveQuery);
        when(archiveQuery.getSingleResult()).thenReturn(0);

        ConsentEvidenceRetentionWorker worker = new ConsentEvidenceRetentionWorker();
        worker.entityManager = entityManager;
        worker.enabled = true;

        worker.archiveExpiredConsentEvidence();

        verify(entityManager).createNativeQuery("SELECT public.archive_expired_consent_records(now(), 250)");
        verify(archiveQuery).getSingleResult();
    }
}
