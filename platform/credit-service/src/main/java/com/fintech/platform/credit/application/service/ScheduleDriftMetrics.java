package com.fintech.platform.credit.application.service;

import com.fintech.platform.credit.application.port.out.CreditStorePort;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Credit's equivalent of the ledger's reconciliation gauge.
 *
 * <p>A loan's stored schedule must always sum to its principal — the amortisation
 * calculator guarantees it at generation time, but a bad migration, a manual UPDATE, or a
 * future bug can break it afterwards. An invariant that is only checked once, at birth,
 * is not really enforced.
 *
 * <p>Follows the same three rules the ledger learned the hard way: start at -1 rather than
 * 0 so "not yet checked" never reads as "clean", keep the last value when a sweep fails so
 * an outage cannot report zero drift, and publish a last-success timestamp so staleness is
 * detectable on its own.
 */
@Component
class ScheduleDriftMetrics {

    private static final Logger log = LoggerFactory.getLogger(ScheduleDriftMetrics.class);

    private static final int SAMPLE_LIMIT = 100;

    private final CreditStorePort store;
    private final Clock clock;

    private final AtomicLong driftingLoans = new AtomicLong(-1);
    private final AtomicLong outstandingPrincipal = new AtomicLong(-1);
    private final AtomicLong lastSuccessEpochSeconds = new AtomicLong(0);

    ScheduleDriftMetrics(CreditStorePort store, Clock clock, MeterRegistry meterRegistry) {
        this.store = store;
        this.clock = clock;

        Gauge.builder("credit_schedule_drift_loans", driftingLoans, AtomicLong::get)
                .description("Loans whose stored schedule no longer sums to their principal; "
                        + "-1 means the check has not completed since startup")
                .register(meterRegistry);

        Gauge.builder("credit_outstanding_principal_minor", outstandingPrincipal, AtomicLong::get)
                .description("Total principal outstanding across the portfolio")
                .register(meterRegistry);

        Gauge.builder("credit_drift_check_last_success_epoch_seconds", lastSuccessEpochSeconds,
                        AtomicLong::get)
                .description("When the drift check last completed; staleness invalidates the "
                        + "drift gauge above")
                .register(meterRegistry);
    }

    @Scheduled(initialDelayString = "${credit.batch.drift-initial-delay-ms:15000}",
            fixedDelayString = "${credit.batch.drift-interval-ms:300000}")
    void checkForDrift() {
        try {
            List<UUID> drifting = store.findLoansWithScheduleDrift(SAMPLE_LIMIT);
            driftingLoans.set(drifting.size());
            outstandingPrincipal.set(store.sumOutstandingPrincipalMinor());
            lastSuccessEpochSeconds.set(Instant.now(clock).getEpochSecond());

            if (!drifting.isEmpty()) {
                // ERROR, and it pages: a schedule that does not sum to its principal means
                // the bank is telling a customer they owe the wrong amount.
                log.error("Schedule drift detected on {} loan(s): {}", drifting.size(), drifting);
            }
        } catch (RuntimeException e) {
            // Leave the previous values. Zeroing them here would report "no drift" when
            // the truth is "we could not check".
            log.error("Schedule drift check failed; metrics are now stale", e);
        }
    }
}
