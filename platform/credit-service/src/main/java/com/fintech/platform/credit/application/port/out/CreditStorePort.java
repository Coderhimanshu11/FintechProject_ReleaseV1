package com.fintech.platform.credit.application.port.out;

import com.fintech.platform.credit.application.port.in.ApplicationView;
import com.fintech.platform.credit.application.port.in.InstallmentView;
import com.fintech.platform.credit.application.port.in.LoanView;
import com.fintech.platform.credit.domain.model.ApplicationStatus;
import com.fintech.platform.credit.domain.model.InstallmentStatus;
import com.fintech.platform.credit.domain.model.LoanStatus;
import com.fintech.platform.credit.domain.model.ScheduledInstallment;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Persistence port. Two rules run through every method here:
 *
 * <ul>
 *   <li><strong>State changes are compare-and-set.</strong> A live request, a retry, and
 *       the recovery scheduler can all touch the same loan concurrently; the loser sees
 *       {@code false} and reloads rather than overwriting.</li>
 *   <li><strong>Money and its event commit together.</strong> The {@code ...AndRecord}
 *       variants write the state change and the outbox row in one transaction, so a loan
 *       can never be ACTIVE without its {@code LoanDisbursed} event durably queued.</li>
 * </ul>
 */
public interface CreditStorePort {

    // --- applications ---------------------------------------------------------------

    ApplicationView insertApplication(NewApplication application) throws DuplicateClientKeyException;

    Optional<ApplicationView> findApplicationById(UUID applicationId);

    Optional<ApplicationView> findApplicationByClientKey(String clientIdempotencyKey);

    boolean recordDecision(UUID applicationId, ApplicationStatus expected, ApplicationStatus next,
                           String reasonCode, String reason, Integer riskScore, OutboxEvent event);

    // --- loans ----------------------------------------------------------------------

    /** Creates the loan and its full schedule in one transaction, or neither. */
    LoanView createLoanWithSchedule(NewLoan loan, List<ScheduledInstallment> schedule);

    Optional<LoanView> findLoanById(UUID loanId);

    Optional<LoanView> findLoanByApplicationId(UUID applicationId);

    List<LoanView> findLoansByCustomer(UUID customerId);

    boolean advanceLoanStatus(UUID loanId, LoanStatus expected, LoanStatus next);

    boolean activateAndRecord(UUID loanId, LoanStatus expected, UUID ledgerEntryId, Instant disbursedAt,
                              OutboxEvent event);

    boolean failDisbursementAndRecord(UUID loanId, LoanStatus expected, String reason, OutboxEvent event);

    boolean closeAndRecord(UUID loanId, LoanStatus expected, OutboxEvent event);

    /** Loans parked in DISBURSEMENT_PENDING long enough to be worth re-driving. */
    List<LoanView> findResumableDisbursements(Instant idleSince, int limit);

    // --- installments ---------------------------------------------------------------

    List<InstallmentView> findSchedule(UUID loanId);

    Optional<InstallmentView> findNextPayable(UUID loanId);

    /**
     * Applies a payment to an installment, updates the loan's outstanding principal, and
     * queues the event — one transaction. Returns false if the installment moved first.
     */
    boolean applyRepayment(UUID installmentId, InstallmentStatus expected, long amountMinor,
                           InstallmentStatus next, long principalPortionMinor, Instant paidAt,
                           OutboxEvent event);

    /** Bulk status sweep for the nightly job; returns the number of rows moved. */
    int markInstallments(InstallmentStatus from, InstallmentStatus to, LocalDate onOrBefore, int limit);

    List<InstallmentView> findByStatusDueOnOrBefore(InstallmentStatus status, LocalDate date, int limit);

    long countInstallmentsByStatus(InstallmentStatus status);

    // --- credit lines and accrual ----------------------------------------------------

    List<CreditLineRecord> findAccruableLines(LocalDate accrualDate, int limit);

    /**
     * Records one day's interest for one line.
     *
     * @return false when the row already existed — the {@code (line_id, accrual_date)}
     *         unique constraint is what makes a batch rerun a no-op, rather than the
     *         scheduler being careful
     */
    boolean recordAccrual(UUID lineId, LocalDate accrualDate, long interestMinor, OutboxEvent event);

    // --- reconciliation --------------------------------------------------------------

    /** Loans whose stored schedule no longer sums to their principal. Should be empty. */
    List<UUID> findLoansWithScheduleDrift(int limit);

    long sumOutstandingPrincipalMinor();

    // --- records ---------------------------------------------------------------------

    record NewApplication(UUID id, String clientIdempotencyKey, UUID customerId, long principalMinor,
                          String currency, int termMonths, int annualRateBp, long proposedEmiMinor,
                          ApplicationStatus status, String requestedBy) {
    }

    record NewLoan(UUID id, UUID applicationId, UUID customerId, UUID disbursementAccountId,
                   long principalMinor, String currency, int annualRateBp, int termMonths,
                   long emiMinor, String ledgerEntryRef) {
    }

    record CreditLineRecord(UUID id, UUID customerId, long limitMinor, long drawnMinor,
                            int dailyRateBp, String currency) {
    }

    record OutboxEvent(String aggregateId, String eventType, int eventVersion, Object payload) {
    }

    class DuplicateClientKeyException extends RuntimeException {
        public DuplicateClientKeyException(String key) {
            super("client idempotency key already used: " + key);
        }
    }
}
