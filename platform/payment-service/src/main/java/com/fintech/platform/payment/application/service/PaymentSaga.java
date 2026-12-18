package com.fintech.platform.payment.application.service;

import com.fintech.platform.payment.application.event.PaymentEvents;
import com.fintech.platform.payment.application.port.in.PaymentView;
import com.fintech.platform.payment.application.port.out.LedgerPort;
import com.fintech.platform.payment.application.port.out.LedgerPort.LedgerRejectedException;
import com.fintech.platform.payment.application.port.out.LedgerPort.LedgerUnavailableException;
import com.fintech.platform.payment.application.port.out.PaymentStorePort;
import com.fintech.platform.payment.application.port.out.PaymentStorePort.OutboxEvent;
import com.fintech.platform.payment.application.port.out.RiskPort;
import com.fintech.platform.payment.config.PaymentProperties;
import com.fintech.platform.payment.domain.exception.LimitExceededException;
import com.fintech.platform.payment.domain.exception.PaymentNotFoundException;
import com.fintech.platform.payment.domain.model.PaymentStatus;
import com.fintech.platform.payment.domain.model.PaymentType;
import com.fintech.platform.payment.domain.service.LimitPolicy;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

/**
 * The orchestrated saga. Each step advances the persisted state machine via CAS and is
 * individually committed, so a crash at any point leaves a resumable payment. The
 * ledger posting is the pivot: before it, failing is trivial (nothing moved); at it,
 * an unknown outcome parks the payment (LEDGER_PENDING) for idempotent re-drive —
 * never a blind retry, never a double post.
 */
@Service
public class PaymentSaga {

    private static final Logger log = LoggerFactory.getLogger(PaymentSaga.class);

    static final String REASON_LIMIT_EXCEEDED = "LIMIT_EXCEEDED";
    static final String REASON_RISK_REJECTED = "RISK_REJECTED";
    static final String REASON_RISK_UNAVAILABLE = "RISK_UNAVAILABLE";

    private final PaymentStorePort store;
    private final LedgerPort ledger;
    private final RiskPort risk;
    private final LimitPolicy limitPolicy;
    private final Clock clock;
    private final MeterRegistry meterRegistry;
    private final Timer sagaDuration;
    private final long riskFailOpenBelowMinor;

    public PaymentSaga(PaymentStorePort store, LedgerPort ledger, RiskPort risk, LimitPolicy limitPolicy, Clock clock, MeterRegistry meterRegistry, PaymentProperties properties) {
        this.store = store;
        this.ledger = ledger;
        this.risk = risk;
        this.limitPolicy = limitPolicy;
        this.clock = clock;
        this.meterRegistry = meterRegistry;
        // Buckets rather than per-instance percentiles: averaging three pods' p99 values
        // is not the fleet p99, and the SLO is a fleet-level statement. Buckets sum.
        this.sagaDuration = Timer.builder("payment_saga_duration").description("End-to-end saga latency, initiation to terminal state").publishPercentileHistogram().minimumExpectedValue(Duration.ofMillis(10)).maximumExpectedValue(Duration.ofSeconds(30)).register(meterRegistry);
        this.riskFailOpenBelowMinor = properties.risk().failOpenBelowMinor();
    }

    /**
     * Drives the payment as far as it can go right now; returns the resulting state.
     */
    public PaymentView advance(PaymentView payment) {
        PaymentView current = payment;
        if (current.status() == PaymentStatus.RECEIVED) {
            current = riskStep(current);
            if (current.status() != PaymentStatus.RISK_APPROVED) {
                return current;
            }
        }
        if (current.status() == PaymentStatus.RISK_APPROVED || current.status() == PaymentStatus.LEDGER_PENDING) {
            current = ledgerStep(current);
            if (current.status() != PaymentStatus.POSTED) {
                return current;
            }
        }
        if (current.status() == PaymentStatus.POSTED) {
            current = completeStep(current);
        }
        return current;
    }

    private PaymentView riskStep(PaymentView payment) {
        try {
            if (payment.type() != PaymentType.DEPOSIT) {
                Instant startOfDay = clock.instant().truncatedTo(ChronoUnit.DAYS);
                long spent = store.dailyOutflowMinor(payment.sourceAccountId(), startOfDay);
                limitPolicy.ensureWithinLimits(payment.amountMinor(), spent);
            }
        } catch (LimitExceededException e) {
            return fail(payment, REASON_LIMIT_EXCEEDED);
        }
        RiskPort.RiskDecision decision = risk.assess(payment);
        if (decision == RiskPort.RiskDecision.REJECTED) {
            return fail(payment, REASON_RISK_REJECTED);
        }
        if (decision == RiskPort.RiskDecision.UNAVAILABLE && !proceedWithoutRisk(payment)) {
            return fail(payment, REASON_RISK_UNAVAILABLE);
        }
        if (decision == RiskPort.RiskDecision.REVIEW) {
            // Money still moves; the flag exists so ops can inspect after the fact.
            meterRegistry.counter("payment_risk_review_total").increment();
            log.info("Payment {} flagged for post-hoc review", payment.id());
        }
        store.advanceStatus(payment.id(), PaymentStatus.RECEIVED, PaymentStatus.RISK_APPROVED);
        return reload(payment);
    }

    /**
     * The unavailable-risk policy: below the configured amount the platform accepts the
     * risk in exchange for staying available, above it the payment fails closed.
     * Blocking every small payment during an analytics outage is self-inflicted
     * downtime; waving through a large one is self-inflicted fraud loss. The threshold
     * is where the business states its appetite, so it lives in configuration.
     */
    private boolean proceedWithoutRisk(PaymentView payment) {
        boolean failOpen = payment.amountMinor() <= riskFailOpenBelowMinor;
        meterRegistry.counter("payment_risk_unavailable_total", "policy", failOpen ? "fail_open" : "fail_closed").increment();
        if (!failOpen) {
            log.warn("Payment {} failed closed: risk unavailable and amount {} exceeds " + "fail-open threshold {}", payment.id(), payment.amountMinor(), riskFailOpenBelowMinor);
        }
        return failOpen;
    }

    private PaymentView ledgerStep(PaymentView payment) {
        PaymentStatus expected = payment.status();
        try {
            LedgerPort.LedgerReceipt receipt = ledger.post(payment);
            store.markPosted(payment.id(), expected, receipt.entryId());
            return reload(payment);
        } catch (LedgerRejectedException e) {
            log.info("Payment {} rejected by ledger: {}", payment.id(), e.code());
            return fail(payment, e.code());
        } catch (LedgerUnavailableException e) {
            log.warn("Payment {} parked, ledger unavailable: {}", payment.id(), e.getMessage());
            meterRegistry.counter("payment_parked_total").increment();
            store.advanceStatus(payment.id(), expected, PaymentStatus.LEDGER_PENDING);
            return reload(payment);
        }
    }

    private PaymentView completeStep(PaymentView payment) {
        PaymentView posted = reload(payment);
        boolean claimed = store.completeAndRecord(payment.id(), new OutboxEvent(payment.id().toString(), PaymentEvents.COMPLETED_TYPE, PaymentEvents.VERSION, new PaymentEvents.PaymentCompleted(posted.id(), notificationRecipient(posted), posted.type().name(), posted.sourceAccountId(), posted.destinationAccountId(), posted.amountMinor(), posted.currency(), posted.ledgerEntryId(), clock.instant())));
        if (claimed) {
            meterRegistry.counter("payment_completed_total").increment();
            recordSagaDuration(posted);
        }
        return reload(payment);
    }

    private PaymentView fail(PaymentView payment, String reason) {
        boolean claimed = store.failAndRecord(payment.id(), reason, new OutboxEvent(payment.id().toString(), PaymentEvents.FAILED_TYPE, PaymentEvents.VERSION, new PaymentEvents.PaymentFailed(payment.id(), notificationRecipient(payment), payment.type().name(), payment.sourceAccountId(), payment.destinationAccountId(), payment.amountMinor(), payment.currency(), reason, clock.instant())));
        if (claimed) {
            meterRegistry.counter("payment_failed_total", "reason", reason).increment();
        }
        return reload(payment);
    }

    private void recordSagaDuration(PaymentView payment) {
        sagaDuration.record(Duration.between(payment.createdAt(), clock.instant()));
    }

    private PaymentView reload(PaymentView payment) {
        return store.findById(payment.id()).orElseThrow(() -> new PaymentNotFoundException(payment.id()));
    }

    private UUID notificationRecipient(PaymentView payment) {
        String requestedBy = payment.requestedBy();

        if (requestedBy == null || requestedBy.isBlank()) {
            return null;
        }

        try {
            return UUID.fromString(requestedBy);
        } catch (IllegalArgumentException e) {
            log.debug("Payment {} has no UUID notification recipient", payment.id());
            return null;
        }
    }
}
