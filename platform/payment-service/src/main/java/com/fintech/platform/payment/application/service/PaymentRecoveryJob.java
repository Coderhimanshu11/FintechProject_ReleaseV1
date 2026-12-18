package com.fintech.platform.payment.application.service;

import com.fintech.platform.payment.application.port.in.PaymentView;
import com.fintech.platform.payment.application.port.out.PaymentStorePort;
import com.fintech.platform.payment.config.PaymentProperties;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.util.List;

/**
 * Resumes sagas that stopped mid-flight — crash, restart, or a parked LEDGER_PENDING
 * payment waiting out a ledger outage. Safe on every replica simultaneously: each step
 * is a status-CAS, so two resumers can't double-drive a payment, and the ledger call is
 * idempotent by key anyway.
 */
@Service
public class PaymentRecoveryJob {

    private static final Logger log = LoggerFactory.getLogger(PaymentRecoveryJob.class);

    private final PaymentStorePort store;
    private final PaymentSaga saga;
    private final PaymentProperties properties;
    private final Clock clock;
    private final MeterRegistry meterRegistry;

    public PaymentRecoveryJob(PaymentStorePort store, PaymentSaga saga,
                              PaymentProperties properties, Clock clock,
                              MeterRegistry meterRegistry) {
        this.store = store;
        this.saga = saga;
        this.properties = properties;
        this.clock = clock;
        this.meterRegistry = meterRegistry;
    }

    @Scheduled(fixedDelayString = "${payment.recovery.poll-interval-ms}")
    public void resumeStuckPayments() {
        var idleSince = clock.instant()
                .minus(Duration.ofMillis(properties.recovery().stuckAfterMs()));
        List<PaymentView> stuck = store.findResumable(idleSince, properties.recovery().batchSize());
        for (PaymentView payment : stuck) {
            try {
                PaymentView result = saga.advance(payment);
                if (result.status().isTerminal()) {
                    meterRegistry.counter("payment_recovered_total").increment();
                    log.info("Recovered payment {} -> {}", payment.id(), result.status());
                }
            } catch (RuntimeException e) {
                log.warn("Recovery attempt for payment {} failed: {}", payment.id(), e.getMessage());
            }
        }
    }
}
