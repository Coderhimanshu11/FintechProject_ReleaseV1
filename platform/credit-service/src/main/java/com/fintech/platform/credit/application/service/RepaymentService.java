package com.fintech.platform.credit.application.service;

import com.fintech.platform.credit.application.event.CreditEvents;
import com.fintech.platform.credit.application.port.in.InstallmentView;
import com.fintech.platform.credit.application.port.in.LoanView;
import com.fintech.platform.credit.application.port.in.RepayLoanUseCase;
import com.fintech.platform.credit.application.port.out.CreditStorePort;
import com.fintech.platform.credit.application.port.out.CreditStorePort.OutboxEvent;
import com.fintech.platform.credit.application.port.out.IdempotencyCachePort;
import com.fintech.platform.credit.application.port.out.LedgerPort;
import com.fintech.platform.credit.application.port.out.LedgerPort.LedgerRejectedException;
import com.fintech.platform.credit.application.port.out.LedgerPort.LedgerUnavailableException;
import com.fintech.platform.credit.application.port.out.LedgerPort.PostingRequest;
import com.fintech.platform.credit.config.CreditProperties;
import com.fintech.platform.credit.domain.exception.InvalidRepaymentException;
import com.fintech.platform.credit.domain.exception.LoanNotFoundException;
import com.fintech.platform.credit.domain.model.InstallmentStatus;
import com.fintech.platform.credit.domain.model.LoanStatus;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.util.UUID;

/**
 * Applies a customer repayment to the next open installment.
 *
 * <p>Ordering is deliberate and is the whole safety argument: <strong>money moves in the
 * ledger first, then the installment is updated.</strong> If the process dies between the
 * two, the customer has paid and the installment still shows outstanding — visible,
 * detectable, and fixable by re-driving with the same deterministic {@code entryRef},
 * which the ledger deduplicates.
 *
 * <p>The reverse order would be unrecoverable: an installment marked paid whose money
 * never moved is a silent gift, and nothing downstream would ever notice.
 */
@Service
public class RepaymentService implements RepayLoanUseCase {

    private static final Logger log = LoggerFactory.getLogger(RepaymentService.class);

    private final CreditStorePort store;
    private final LedgerPort ledger;
    private final IdempotencyCachePort cache;
    private final Clock clock;
    private final MeterRegistry meterRegistry;
    private final UUID fundingAccountId;

    public RepaymentService(CreditStorePort store, LedgerPort ledger, IdempotencyCachePort cache,
                            Clock clock, MeterRegistry meterRegistry, CreditProperties properties) {
        this.store = store;
        this.ledger = ledger;
        this.cache = cache;
        this.clock = clock;
        this.meterRegistry = meterRegistry;
        this.fundingAccountId = properties.lending().fundingAccountId();
    }

    @Override
    public RepaymentResult repay(RepayCommand command) {
        if (command.amountMinor() <= 0) {
            throw new InvalidRepaymentException("repayment amount must be positive");
        }

        LoanView loan = store.findLoanById(command.loanId())
                .orElseThrow(() -> new LoanNotFoundException(command.loanId()));
        if (loan.status() != LoanStatus.ACTIVE && loan.status() != LoanStatus.DEFAULTED) {
            throw new InvalidRepaymentException(
                    "loan " + loan.id() + " is " + loan.status() + " and cannot accept repayments");
        }

        InstallmentView installment = store.findNextPayable(loan.id())
                .orElseThrow(() -> new InvalidRepaymentException(
                        "loan " + loan.id() + " has no outstanding installments"));

        long applied = Math.min(command.amountMinor(), installment.outstandingMinor());
        if (applied < command.amountMinor()) {
            // Refuse rather than silently keep the surplus. Over-payment is a real
            // product decision (early settlement) and is not built yet — see design §23.
            throw new InvalidRepaymentException(
                    "amount exceeds the outstanding installment; early settlement is not supported");
        }

        String entryRef = "loan-" + loan.id() + "-emi-" + installment.sequenceNo();

        // Step 1 — money. An unknown outcome must abort before any state is claimed.
        try {
            ledger.post(new PostingRequest(entryRef, command.idempotencyKey(),
                    command.sourceAccountId(), fundingAccountId, applied, loan.currency(),
                    "Loan repayment " + loan.id() + " installment " + installment.sequenceNo()));
        } catch (LedgerRejectedException e) {
            meterRegistry.counter("credit_repayments_total", "outcome", "rejected").increment();
            throw new InvalidRepaymentException("repayment rejected by ledger: " + e.code());
        } catch (LedgerUnavailableException e) {
            meterRegistry.counter("credit_repayments_total", "outcome", "unavailable").increment();
            // Deliberately propagated as a 503. The installment is untouched, so a client
            // retry with the same key is safe: the ledger deduplicates on entryRef.
            throw e;
        }

        // Step 2 — obligation. Interest is settled before principal, which is the
        // convention every amortised loan uses and what the schedule already encodes.
        long remainingAfter = installment.outstandingMinor() - applied;
        InstallmentStatus next = remainingAfter == 0
                ? InstallmentStatus.PAID
                : InstallmentStatus.PARTIAL;
        long principalPortion = principalPortionOf(installment, applied);

        boolean claimed = store.applyRepayment(installment.id(), installment.status(), applied,
                next, principalPortion, clock.instant(), new OutboxEvent(
                        loan.id().toString(), CreditEvents.INSTALLMENT_PAID_TYPE,
                        CreditEvents.VERSION,
                        new CreditEvents.InstallmentPaid(loan.id(), loan.customerId(),
                                installment.sequenceNo(), applied,
                                loan.outstandingPrincipalMinor() - principalPortion,
                                loan.currency(), clock.instant())));

        if (!claimed) {
            // Someone else applied this installment first. The money moved exactly once
            // (the ledger saw one entryRef), so this is a replay, not a loss.
            log.info("Repayment for loan {} installment {} was already applied",
                    loan.id(), installment.sequenceNo());
            LoanView current = reload(loan.id());
            return new RepaymentResult(current.id(), installment.sequenceNo(), applied, 0L,
                    current.outstandingPrincipalMinor(), current.status() == LoanStatus.CLOSED, true);
        }

        meterRegistry.counter("credit_repayments_total", "outcome", next.name().toLowerCase())
                .increment();
        LoanView updated = closeIfSettled(reload(loan.id()));
        return new RepaymentResult(updated.id(), installment.sequenceNo(), applied, remainingAfter,
                updated.outstandingPrincipalMinor(), updated.status() == LoanStatus.CLOSED, false);
    }

    /**
     * How much of this payment reduces principal. Partial payments are applied to
     * interest first, so principal only moves once the period's interest is covered.
     */
    private long principalPortionOf(InstallmentView installment, long applied) {
        long alreadyPaid = installment.paidMinor();
        long interestStillOwed = Math.max(0L, installment.interestMinor() - alreadyPaid);
        return Math.max(0L, applied - interestStillOwed);
    }

    private LoanView closeIfSettled(LoanView loan) {
        if (loan.outstandingPrincipalMinor() > 0L) {
            return loan;
        }
        boolean closed = store.closeAndRecord(loan.id(), loan.status(), new OutboxEvent(
                loan.id().toString(), CreditEvents.LOAN_CLOSED_TYPE, CreditEvents.VERSION,
                new CreditEvents.LoanClosed(loan.id(), loan.customerId(), clock.instant())));
        if (closed) {
            meterRegistry.counter("credit_loans_closed_total").increment();
            log.info("Loan {} fully repaid and closed", loan.id());
        }
        return reload(loan.id());
    }

    private LoanView reload(UUID loanId) {
        return store.findLoanById(loanId).orElseThrow(() -> new LoanNotFoundException(loanId));
    }
}
