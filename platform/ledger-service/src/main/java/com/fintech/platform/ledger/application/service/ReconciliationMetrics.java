package com.fintech.platform.ledger.application.service;

import com.fintech.platform.ledger.application.port.in.LedgerQueries;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Publishes the double-entry invariant as a metric so it can be alerted on.
 *
 * <p>The reconciliation report already exists as an operator endpoint, but an
 * invariant nobody watches is an invariant nobody enforces: drift would sit in the
 * books until a human happened to call the endpoint. This turns it into a monitored
 * signal (design §14).
 *
 * <p>Recon is a full aggregation over the journal, so it runs on its own schedule and
 * the gauges read the cached result. Binding the query directly to a gauge would run
 * it once per Prometheus scrape — a table scan every fifteen seconds, forever.
 */
@Component
class ReconciliationMetrics {

    private static final Logger log = LoggerFactory.getLogger(ReconciliationMetrics.class);

    private final LedgerQueries queries;

    /**
     * Starts at -1 ("never computed") rather than 0. A gauge that reports zero drift
     * because the job has not run yet is worse than no gauge at all: it manufactures
     * confidence. The staleness gauge below is what proves the number is current.
     */
    private final AtomicLong driftAccounts = new AtomicLong(-1);
    private final AtomicLong journalImbalanceMinor = new AtomicLong(-1);
    private final AtomicLong lastSuccessEpochSeconds = new AtomicLong(0);

    ReconciliationMetrics(LedgerQueries queries, MeterRegistry meterRegistry) {
        this.queries = queries;

        Gauge.builder("ledger_recon_drift_accounts", driftAccounts, AtomicLong::get)
                .description("Accounts whose balance projection disagrees with the journal; "
                        + "-1 means reconciliation has not completed since startup")
                .register(meterRegistry);

        Gauge.builder("ledger_recon_journal_imbalance_minor", journalImbalanceMinor, AtomicLong::get)
                .description("Absolute difference between total debits and total credits in minor units")
                .register(meterRegistry);

        Gauge.builder("ledger_recon_last_success_epoch_seconds", lastSuccessEpochSeconds, AtomicLong::get)
                .description("When reconciliation last completed; staleness here invalidates the gauges above")
                .register(meterRegistry);
    }

    @Scheduled(initialDelayString = "${ledger.recon.initial-delay-ms:10000}",
            fixedDelayString = "${ledger.recon.interval-ms:60000}")
    void reconcile() {
        try {
            LedgerQueries.ReconReport report = queries.recon();
            long imbalance = Math.abs(report.totalDebitsMinor() - report.totalCreditsMinor());
            int drifting = report.drift().size();

            driftAccounts.set(drifting);
            journalImbalanceMinor.set(imbalance);
            lastSuccessEpochSeconds.set(Instant.now().getEpochSecond());

            if (drifting > 0 || !report.journalBalanced()) {
                // Deliberately ERROR: this is the one condition where the books are wrong.
                log.error("Ledger reconciliation FAILED: {} drifting accounts, imbalance {} minor units",
                        drifting, imbalance);
            }
        } catch (RuntimeException e) {
            // Leave the previous values in place and let the staleness gauge decay. Zeroing
            // them on failure would report "no drift" when the truth is "we do not know".
            log.error("Reconciliation sweep failed; metrics are now stale", e);
        }
    }
}
