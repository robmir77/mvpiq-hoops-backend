package com.mvpiq.service;

import io.quarkus.scheduler.Scheduled;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jboss.logging.Logger;

@ApplicationScoped
public class ConsentEvidenceRetentionWorker {
    private static final Logger LOG = Logger.getLogger(ConsentEvidenceRetentionWorker.class);

    @Inject
    EntityManager entityManager;

    @ConfigProperty(name = "data.retention.consent.enabled", defaultValue = "false")
    boolean enabled;

    /**
     * Disabled by default. Enable only after V20261226_2 and the hold-serialization
     * migration V20261226_5 have been applied to Validation and the retention hold
     * process has an accountable owner.
     */
    @Scheduled(cron = "0 15 3 * * ?", concurrentExecution = Scheduled.ConcurrentExecution.SKIP)
    void archiveExpiredConsentEvidence() {
        if (!enabled) return;
        try {
            Number archived = (Number) entityManager
                    .createNativeQuery("SELECT public.archive_expired_consent_records(now(), 250)")
                    .getSingleResult();
            int count = archived == null ? 0 : archived.intValue();
            if (count > 0) {
                LOG.infof("Consent retention archived %d expired evidence groups", count);
            }
        } catch (RuntimeException failure) {
            // Do not log SQL/provider payloads or personal data.
            LOG.error("Consent retention job failed; source ledger was not intentionally modified", failure);
        }
    }
}
