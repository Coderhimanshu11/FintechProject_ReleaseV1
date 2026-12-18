package com.fintech.platform.credit.application.service;

import com.fintech.platform.credit.application.event.CreditEvents;
import com.fintech.platform.credit.application.port.in.LoanView;
import com.fintech.platform.credit.application.port.out.CreditStorePort;
import com.fintech.platform.credit.application.port.out.CreditStorePort.OutboxEvent;
import com.fintech.platform.credit.application.port.out.LedgerPort;
import com.fintech.platform.credit.application.port.out.LedgerPort.LedgerRejectedException;
import com.fintech.platform.credit.application.port.out.LedgerPort.LedgerUnavailableException;
import com.fintech.platform.credit.application.port.out.LedgerPort.PostingRequest;
import com.fintech.platform.credit.config.CreditProperties;
import com.fintech.platform.credit.domain.exception.LoanNotFoundException;
import com.fintech.platform.credit.domain.model.LoanStatus;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.util.UUID;

/**
 * Moves an approved loan from PENDING_DISBURSEMENT to ACTIVE.
 *
 * <p>The ledger posting is the pivot. Before it, failing costs nothing — no money has
 * moved and the loan simply never activates. At it, three outcomes are possible and only
 * two of them are answers:
 *
 * <ul>
 *   <li><strong>Accepted</strong> — activate the loan and queue {@code LoanDisbursed} in
 *       the same transaction.</li>
 *   <li><strong>Rejected</strong> — the ledger decided (frozen account, bad currency).
 *       Fail the disbursement; retrying a decision just gets the same decision.</li>
 *   <li><strong>Unknown</strong> — timeout or open circuit. <em>Nobody knows whether the
 *       money moved.</em> Park in DISBURSEMENT_PENDING and let the recovery job re-drive
 *       with the same deterministic {@code entryRef}, which the ledger deduplicates. A
 *       blind retry here is how a customer gets paid twice.</li>
 * </ul>
 *
 * <p>Every step is an individually committed compare-and-set, so a crash at any point
 * leaves a loan that the recovery job can resume rather than a half-written one.
 */
@Service
public class DisbursementSaga {

    private static final Logger log = LoggerFactory.getLogger(DisbursementSaga.class);

    static final String REASON_LEDGER_REJECTED = "LEDGER_REJECTED";

    private final CreditStorePort store;
    private final LedgerPort ledger;
    private final Clock clock;
    private final MeterRegistry meterRegistry;
    private final Timer disbursementDuration;
    private final UUID fundingAccountId;

    public DisbursementSaga(CreditStorePort store, LedgerPort ledger, Clock clock,
                            MeterRegistry meterRegistry, CreditProperties properties) {
        this.store = store;
        this.ledger = ledger;
        this.clock = clock;
        this.meterRegistry = meterRegistry;
        this.fundingAccountId = properties.lending().fundingAccountId();
        this.disbursementDuration = Timer.builder("credit_disbursement_duration")
                .description("Loan creation to ACTIVE")
                .publishPercentileHistogram()
                .minimumExpectedValue(Duration.ofMillis(10))
                .maximumExpectedValue(Duration.ofSeconds(30))
                .register(meterRegistry);
    }

    /**
     * Drives the loan as far as it can go. Safe to call repeatedly on the same loan:
     * a loan already ACTIVE or failed is returned untouched, which is what makes both
     * the retry path and the recovery job safe.
     */
    public LoanView advance(LoanView loan) {
        if (loan.status() == LoanStatus.ACTIVE || loan.status().isTerminal()) {
            return loan;
        }
        return ledgerStep(loan);
    }

    private LoanView ledgerStep(LoanView loan) {
        LoanStatus expected = loan.status();
        try {
            LedgerPort.LedgerReceipt receipt = ledger.post(new PostingRequest(
                    loan.ledgerEntryRef(),
                    loan.ledgerEntryRef(),
                    // Double entry: the money leaves the bank's funding account and
                    // arrives in the customer's. It cannot come from nowhere.
                    fundingAccountId,
                    loan.disbursementAccountId(),
                    loan.principalMinor(),
                    loan.currency(),
                    "Loan disbursement " + loan.id()));
            return activate(loan, expected, receipt.entryId());
        } catch (LedgerRejectedException e) {
            log.info("Loan {} disbursement rejected by ledger: {}", loan.id(), e.code());
            return fail(loan, expected, REASON_LEDGER_REJECTED + ":" + e.code());
        } catch (LedgerUnavailableException e) {
            // The outcome is unknown. Park; never guess.
            log.warn("Loan {} parked, ledger unavailable: {}", loan.id(), e.getMessage());
            meterRegistry.counter("credit_parked_total").increment();
            store.advanceLoanStatus(loan.id(), expected, LoanStatus.DISBURSEMENT_PENDING);
            return reload(loan.id());
        }
    }

    private LoanView activate(LoanView loan, LoanStatus expected, UUID ledgerEntryId) {
        boolean claimed = store.activateAndRecord(loan.id(), expected, ledgerEntryId,
                clock.instant(), new OutboxEvent(
                        loan.id().toString(), CreditEvents.DISBURSED_TYPE, CreditEvents.VERSION,
                        new CreditEvents.LoanDisbursed(loan.id(), loan.applicationId(),
                                loan.customerId(), loan.disbursementAccountId(),
                                loan.principalMinor(), loan.currency(), loan.emiMinor(),
                                ledgerEntryId, clock.instant())));
        if (claimed) {
            // Only the winner of the CAS counts it, so a concurrent recovery re-drive
            // cannot inflate the disbursed total.
            meterRegistry.counter("credit_disbursed_total").increment();
            meterRegistry.counter("credit_disbursed_amount_minor_total")
                    .increment(loan.principalMinor());
            disbursementDuration.record(Duration.between(loan.createdAt(), clock.instant()));
        }
        return reload(loan.id());
    }

    private LoanView fail(LoanView loan, LoanStatus expected, String reason) {
        boolean claimed = store.failDisbursementAndRecord(loan.id(), expected, reason,
                new OutboxEvent(loan.id().toString(), CreditEvents.DISBURSEMENT_FAILED_TYPE,
                        CreditEvents.VERSION,
                        new CreditEvents.DisbursementFailed(loan.id(), loan.customerId(), reason,
                                clock.instant())));
        if (claimed) {
            meterRegistry.counter("credit_disbursement_failed_total", "reason", reason).increment();
        }
        return reload(loan.id());
    }

    private LoanView reload(UUID loanId) {
        return store.findLoanById(loanId).orElseThrow(() -> new LoanNotFoundException(loanId));
    }
}
