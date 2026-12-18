package com.fintech.platform.credit.application.service;

import com.fintech.platform.credit.application.port.in.LoanView;
import com.fintech.platform.credit.application.port.out.CreditStorePort;
import com.fintech.platform.credit.config.CreditProperties;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

/**
 * Re-drives loans parked in DISBURSEMENT_PENDING.
 *
 * <p>Parking is what the saga does when the ledger's answer is unknown. Something has to
 * come back later and ask again, or the loan sits forever and a customer never receives
 * money the bank may already have sent. That "something" is this job.
 *
 * <p>It re-drives through the same saga with the same deterministic {@code entryRef}, so
 * the ledger either replays the original entry or posts it for the first time. There is
 * no path here that posts twice.
 *
 * <p>One loan's failure never stops the batch: each is isolated, because a single poison
 * loan halting recovery would strand every other parked customer behind it.
 */
@Component
public class DisbursementRecoveryJob {

    private static final Logger log = LoggerFactory.getLogger(DisbursementRecoveryJob.class);

    private final CreditStorePort store;
    private final DisbursementSaga saga;
    private final Clock clock;
    private final MeterRegistry meterRegistry;
    private final Duration recoverAfter;
    private final int batchSize;

    public DisbursementRecoveryJob(CreditStorePort store, DisbursementSaga saga, Clock clock,
                                   MeterRegistry meterRegistry, CreditProperties properties) {
        this.store = store;
        this.saga = saga;
        this.clock = clock;
        this.meterRegistry = meterRegistry;
        this.recoverAfter = Duration.ofSeconds(properties.batch().recoveryAfterSeconds());
        this.batchSize = properties.batch().claimBatchSize();
    }

    @Scheduled(fixedDelayString = "${credit.batch.recovery-interval-ms:15000}")
    public void recoverParkedDisbursements() {
        Instant idleSince = clock.instant().minus(recoverAfter);
        List<LoanView> parked = store.findResumableDisbursements(idleSince, batchSize);
        if (parked.isEmpty()) {
            return;
        }

        log.info("Recovering {} parked disbursement(s)", parked.size());
        for (LoanView loan : parked) {
            try {
                LoanView result = saga.advance(loan);
                if (result.status() != loan.status()) {
                    meterRegistry.counter("credit_recovered_total").increment();
                    log.info("Recovered loan {} -> {}", loan.id(), result.status());
                }
            } catch (RuntimeException e) {
                // Log and continue. The next tick retries this loan; blocking the rest of
                // the batch on it would turn one bad loan into an outage for all of them.
                meterRegistry.counter("credit_recovery_errors_total").increment();
                log.error("Recovery failed for loan {}; will retry next tick", loan.id(), e);
            }
        }
    }
}
