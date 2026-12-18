package com.fintech.platform.credit.application.event;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * Event payloads published on {@code fintech.credit.events.v1}.
 *
 * <p>Payloads are additive-only. A breaking change ships as a new type at {@code .v2}
 * alongside {@code .v1} rather than mutating these records, because a consumer that has
 * not deployed yet must keep working — that is the entire point of asynchronous
 * integration (design §6).
 */
public final class CreditEvents {

    public static final int VERSION = 1;

    public static final String APPLICATION_SUBMITTED_TYPE = "credit.application.submitted";
    public static final String APPROVED_TYPE = "credit.loan.approved";
    public static final String REJECTED_TYPE = "credit.loan.rejected";
    public static final String DISBURSED_TYPE = "credit.loan.disbursed";
    public static final String DISBURSEMENT_FAILED_TYPE = "credit.loan.disbursement_failed";
    public static final String INSTALLMENT_DUE_TYPE = "credit.installment.due";
    public static final String INSTALLMENT_PAID_TYPE = "credit.installment.paid";
    public static final String LOAN_OVERDUE_TYPE = "credit.loan.overdue";
    public static final String LOAN_CLOSED_TYPE = "credit.loan.closed";
    public static final String INTEREST_ACCRUED_TYPE = "credit.line.interest_accrued";
    public static final String CARD_ISSUED_TYPE = "credit.card.issued";
    public static final String CARD_BLOCKED_TYPE = "credit.card.blocked";

    private CreditEvents() {
    }

    public record ApplicationSubmitted(UUID applicationId, UUID customerId, long principalMinor,
                                       String currency, int termMonths, Instant occurredAt) {
    }

    public record LoanApproved(UUID applicationId, UUID customerId, long principalMinor,
                               String currency, int termMonths, int annualRateBp, long emiMinor,
                               Instant occurredAt) {
    }

    /** Carries the reason: notification-service renders it, and auditors read it. */
    public record LoanRejected(UUID applicationId, UUID customerId, String reasonCode,
                               String reason, Instant occurredAt) {
    }

    public record LoanDisbursed(UUID loanId, UUID applicationId, UUID customerId,
                                UUID disbursementAccountId, long principalMinor, String currency,
                                long emiMinor, UUID ledgerEntryId, Instant occurredAt) {
    }

    public record DisbursementFailed(UUID loanId, UUID customerId, String reason,
                                     Instant occurredAt) {
    }

    public record InstallmentDue(UUID loanId, UUID customerId, int sequenceNo, LocalDate dueDate,
                                 long totalMinor, String currency, Instant occurredAt) {
    }

    public record InstallmentPaid(UUID loanId, UUID customerId, int sequenceNo, long paidMinor,
                                  long outstandingPrincipalMinor, String currency,
                                  Instant occurredAt) {
    }

    public record LoanOverdue(UUID loanId, UUID customerId, int sequenceNo, LocalDate dueDate,
                              long outstandingMinor, String currency, Instant occurredAt) {
    }

    public record LoanClosed(UUID loanId, UUID customerId, Instant occurredAt) {
    }

    public record InterestAccrued(UUID lineId, UUID customerId, LocalDate accrualDate,
                                  long interestMinor, String currency, Instant occurredAt) {
    }

    /** Never carries a PAN or a token — only what a UI may safely display. */
    public record CardIssued(UUID cardId, UUID lineId, UUID customerId, String lastFour,
                             Instant occurredAt) {
    }

    public record CardBlocked(UUID cardId, UUID customerId, String reason, Instant occurredAt) {
    }
}
