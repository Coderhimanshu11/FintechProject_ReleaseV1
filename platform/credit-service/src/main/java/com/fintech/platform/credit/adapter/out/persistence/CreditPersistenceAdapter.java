package com.fintech.platform.credit.adapter.out.persistence;

import com.fintech.platform.commons.id.Uuids;
import com.fintech.platform.credit.application.port.in.ApplicationView;
import com.fintech.platform.credit.application.port.in.InstallmentView;
import com.fintech.platform.credit.application.port.in.LoanView;
import com.fintech.platform.credit.application.port.out.CreditStorePort;
import com.fintech.platform.credit.domain.exception.IllegalStateTransitionException;
import com.fintech.platform.credit.domain.model.ApplicationStatus;
import com.fintech.platform.credit.domain.model.InstallmentStatus;
import com.fintech.platform.credit.domain.model.LoanStatus;
import com.fintech.platform.credit.domain.model.ScheduledInstallment;
import com.fintech.platform.outbox.OutboxAppender;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Implements the whole persistence contract.
 *
 * <p>Two invariants are enforced here rather than left to callers:
 *
 * <ul>
 *   <li><strong>State change and event commit together.</strong> Every {@code ...AndRecord}
 *       method writes the CAS and the outbox row inside one {@code @Transactional} unit,
 *       so a loan cannot be ACTIVE without its {@code LoanDisbursed} event queued, and an
 *       event cannot exist for a state that was rolled back.</li>
 *   <li><strong>Illegal transitions fail loudly.</strong> The CAS would silently return
 *       false for a transition the state machine forbids; asserting first turns a
 *       programming error into an exception instead of a mystery no-op.</li>
 * </ul>
 */
@Component
class CreditPersistenceAdapter implements CreditStorePort {

    private static final List<LoanStatus> OUTSTANDING_STATUSES =
            List.of(LoanStatus.ACTIVE, LoanStatus.DEFAULTED, LoanStatus.DISBURSEMENT_PENDING);

    private final LoanApplicationJpaRepository applications;
    private final LoanJpaRepository loans;
    private final InstallmentJpaRepository installments;
    private final CreditLineJpaRepository creditLines;
    private final LineAccrualJpaRepository accruals;
    private final OutboxAppender outboxAppender;
    private final Clock clock;

    CreditPersistenceAdapter(LoanApplicationJpaRepository applications, LoanJpaRepository loans,
                             InstallmentJpaRepository installments,
                             CreditLineJpaRepository creditLines,
                             LineAccrualJpaRepository accruals, OutboxAppender outboxAppender,
                             Clock clock) {
        this.applications = applications;
        this.loans = loans;
        this.installments = installments;
        this.creditLines = creditLines;
        this.accruals = accruals;
        this.outboxAppender = outboxAppender;
        this.clock = clock;
    }

    // --- applications ---------------------------------------------------------------

    @Override
    @Transactional
    public ApplicationView insertApplication(NewApplication application) {
        try {
            LoanApplicationEntity saved = applications.saveAndFlush(new LoanApplicationEntity(
                    application.id(), application.clientIdempotencyKey(), application.customerId(),
                    application.principalMinor(), application.currency(), application.termMonths(),
                    application.annualRateBp(), application.proposedEmiMinor(),
                    application.status(), application.requestedBy(), clock.instant()));
            return saved.toView(null);
        } catch (DataIntegrityViolationException e) {
            // Translated at the flush point so the application layer never sees Spring
            // DAO types — the same boundary discipline the ledger adapter uses.
            throw new DuplicateClientKeyException(application.clientIdempotencyKey());
        }
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<ApplicationView> findApplicationById(UUID applicationId) {
        return applications.findById(applicationId).map(this::toApplicationView);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<ApplicationView> findApplicationByClientKey(String clientIdempotencyKey) {
        return applications.findByIdempotencyKey(clientIdempotencyKey).map(this::toApplicationView);
    }

    @Override
    @Transactional
    public boolean recordDecision(UUID applicationId, ApplicationStatus expected,
                                  ApplicationStatus next, String reasonCode, String reason,
                                  Integer riskScore, OutboxEvent event) {
        requireLegalTransition("application", expected, next, expected.canTransitionTo(next));
        int updated = applications.recordDecision(applicationId, expected, next, reasonCode,
                reason, riskScore, clock.instant());
        if (updated == 1) {
            append(event);
        }
        return updated == 1;
    }

    // --- loans ----------------------------------------------------------------------

    @Override
    @Transactional
    public LoanView createLoanWithSchedule(NewLoan loan, List<ScheduledInstallment> schedule) {
        Instant now = clock.instant();
        LoanEntity saved = loans.saveAndFlush(new LoanEntity(loan.id(), loan.applicationId(),
                loan.customerId(), loan.disbursementAccountId(), loan.principalMinor(),
                loan.currency(), loan.annualRateBp(), loan.termMonths(), loan.emiMinor(),
                loan.ledgerEntryRef(), now));

        List<InstallmentEntity> rows = new ArrayList<>(schedule.size());
        for (ScheduledInstallment s : schedule) {
            rows.add(new InstallmentEntity(Uuids.v7(), loan.id(), s.sequenceNo(), s.dueDate(),
                    s.principalMinor(), s.interestMinor(), s.totalMinor(), now));
        }
        // One transaction with the loan: a loan without its schedule would be an
        // obligation nobody can compute, and a schedule without its loan is an orphan.
        installments.saveAll(rows);

        // The application moves to DISBURSED here so the UNIQUE(application_id) constraint
        // and this status can never disagree about whether a loan exists.
        applications.advanceStatus(loan.applicationId(), ApplicationStatus.APPROVED,
                ApplicationStatus.DISBURSED, now);
        return saved.toView();
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<LoanView> findLoanById(UUID loanId) {
        return loans.findById(loanId).map(LoanEntity::toView);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<LoanView> findLoanByApplicationId(UUID applicationId) {
        return loans.findByApplicationId(applicationId).map(LoanEntity::toView);
    }

    @Override
    @Transactional(readOnly = true)
    public List<LoanView> findLoansByCustomer(UUID customerId) {
        return loans.findByCustomerIdOrderByCreatedAtDesc(customerId).stream()
                .map(LoanEntity::toView)
                .toList();
    }

    @Override
    @Transactional
    public boolean advanceLoanStatus(UUID loanId, LoanStatus expected, LoanStatus next) {
        requireLegalTransition("loan", expected, next, expected.canTransitionTo(next));
        return loans.advanceStatus(loanId, expected, next, clock.instant()) == 1;
    }

    @Override
    @Transactional
    public boolean activateAndRecord(UUID loanId, LoanStatus expected, UUID ledgerEntryId,
                                     Instant disbursedAt, OutboxEvent event) {
        requireLegalTransition("loan", expected, LoanStatus.ACTIVE,
                expected.canTransitionTo(LoanStatus.ACTIVE));
        int updated = loans.activate(loanId, expected, LoanStatus.ACTIVE, ledgerEntryId,
                disbursedAt, clock.instant());
        if (updated == 1) {
            append(event);
        }
        return updated == 1;
    }

    @Override
    @Transactional
    public boolean failDisbursementAndRecord(UUID loanId, LoanStatus expected, String reason,
                                             OutboxEvent event) {
        requireLegalTransition("loan", expected, LoanStatus.DISBURSEMENT_FAILED,
                expected.canTransitionTo(LoanStatus.DISBURSEMENT_FAILED));
        int updated = loans.failDisbursement(loanId, expected, LoanStatus.DISBURSEMENT_FAILED,
                reason, clock.instant());
        if (updated == 1) {
            append(event);
        }
        return updated == 1;
    }

    @Override
    @Transactional
    public boolean closeAndRecord(UUID loanId, LoanStatus expected, OutboxEvent event) {
        requireLegalTransition("loan", expected, LoanStatus.CLOSED,
                expected.canTransitionTo(LoanStatus.CLOSED));
        int updated = loans.close(loanId, expected, LoanStatus.CLOSED, clock.instant());
        if (updated == 1) {
            append(event);
        }
        return updated == 1;
    }

    @Override
    @Transactional(readOnly = true)
    public List<LoanView> findResumableDisbursements(Instant idleSince, int limit) {
        return loans.findResumable(LoanStatus.DISBURSEMENT_PENDING, idleSince,
                        PageRequest.of(0, limit)).stream()
                .map(LoanEntity::toView)
                .toList();
    }

    // --- installments ---------------------------------------------------------------

    @Override
    @Transactional(readOnly = true)
    public List<InstallmentView> findSchedule(UUID loanId) {
        return installments.findByLoanIdOrderBySequenceNoAsc(loanId).stream()
                .map(InstallmentEntity::toView)
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<InstallmentView> findNextPayable(UUID loanId) {
        // Lowest open sequence number: repayments always settle the oldest debt first.
        return installments.findOpen(loanId, InstallmentStatus.PAID, PageRequest.of(0, 1)).stream()
                .findFirst()
                .map(InstallmentEntity::toView);
    }

    @Override
    @Transactional
    public boolean applyRepayment(UUID installmentId, InstallmentStatus expected, long amountMinor,
                                  InstallmentStatus next, long principalPortionMinor,
                                  Instant paidAt, OutboxEvent event) {
        int updated = installments.applyPayment(installmentId, expected, next, amountMinor, paidAt);
        if (updated != 1) {
            return false;
        }
        InstallmentEntity installment = installments.findById(installmentId).orElseThrow();
        if (principalPortionMinor > 0L) {
            loans.reduceOutstanding(installment.toView().loanId(), principalPortionMinor, paidAt);
        }
        append(event);
        return true;
    }

    @Override
    @Transactional
    public int markInstallments(InstallmentStatus from, InstallmentStatus to, LocalDate onOrBefore,
                                int limit) {
        return installments.markInstallments(from, to, onOrBefore, clock.instant());
    }

    @Override
    @Transactional(readOnly = true)
    public List<InstallmentView> findByStatusDueOnOrBefore(InstallmentStatus status, LocalDate date,
                                                           int limit) {
        return installments.findByStatusDue(status, date, PageRequest.of(0, limit)).stream()
                .map(InstallmentEntity::toView)
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public long countInstallmentsByStatus(InstallmentStatus status) {
        return installments.countByStatus(status);
    }

    // --- credit lines and accrual ----------------------------------------------------

    @Override
    @Transactional(readOnly = true)
    public List<CreditLineRecord> findAccruableLines(LocalDate accrualDate, int limit) {
        return creditLines.findAccruable(accrualDate, PageRequest.of(0, limit)).stream()
                .map(CreditLineEntity::toRecord)
                .toList();
    }

    @Override
    @Transactional
    public boolean recordAccrual(UUID lineId, LocalDate accrualDate, long interestMinor,
                                 OutboxEvent event) {
        // ON CONFLICT DO NOTHING rather than insert-and-catch: by the time a
        // DataIntegrityViolationException is caught, the repository boundary has flagged
        // the transaction rollback-only and Postgres has aborted it, so the batch's
        // commit fails. Letting the database answer "already charged" without raising is
        // what actually makes a rerun a no-op.
        int inserted = accruals.insertIfAbsent(Uuids.v7(), lineId, accrualDate, interestMinor,
                clock.instant());
        if (inserted == 0) {
            return false;
        }
        append(event);
        return true;
    }

    // --- reconciliation --------------------------------------------------------------

    @Override
    @Transactional(readOnly = true)
    public List<UUID> findLoansWithScheduleDrift(int limit) {
        return loans.findScheduleDrift(PageRequest.of(0, limit));
    }

    @Override
    @Transactional(readOnly = true)
    public long sumOutstandingPrincipalMinor() {
        return loans.sumOutstanding(OUTSTANDING_STATUSES);
    }

    // --- helpers ----------------------------------------------------------------------

    private ApplicationView toApplicationView(LoanApplicationEntity entity) {
        UUID loanId = loans.findByApplicationId(entity.id())
                .map(loan -> loan.toView().id())
                .orElse(null);
        return entity.toView(loanId);
    }

    private void append(OutboxEvent event) {
        outboxAppender.append(event.aggregateId(), event.eventType(), event.eventVersion(),
                event.payload());
    }

    private void requireLegalTransition(String aggregate, Object from, Object to, boolean legal) {
        if (!legal) {
            throw new IllegalStateTransitionException(aggregate, from, to);
        }
    }
}
