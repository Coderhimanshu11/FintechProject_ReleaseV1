package com.fintech.platform.credit.adapter.out.persistence;

import com.fintech.platform.credit.domain.model.ApplicationStatus;
import com.fintech.platform.credit.domain.model.InstallmentStatus;
import com.fintech.platform.credit.domain.model.LoanStatus;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

interface LoanApplicationJpaRepository extends JpaRepository<LoanApplicationEntity, UUID> {

    Optional<LoanApplicationEntity> findByIdempotencyKey(String idempotencyKey);

    /**
     * Decision CAS. Bulk updates bypass the persistence context, so flush and clear keep
     * a read-back in the same transaction from seeing stale cached state — a lesson the
     * other services already paid for.
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update LoanApplicationEntity a
            set a.status = :next, a.decisionReasonCode = :reasonCode, a.decisionReason = :reason,
                a.riskScore = :riskScore, a.updatedAt = :now, a.version = a.version + 1
            where a.id = :id and a.status = :expected
            """)
    int recordDecision(@Param("id") UUID id, @Param("expected") ApplicationStatus expected,
                       @Param("next") ApplicationStatus next, @Param("reasonCode") String reasonCode,
                       @Param("reason") String reason, @Param("riskScore") Integer riskScore,
                       @Param("now") Instant now);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update LoanApplicationEntity a
            set a.status = :next, a.updatedAt = :now, a.version = a.version + 1
            where a.id = :id and a.status = :expected
            """)
    int advanceStatus(@Param("id") UUID id, @Param("expected") ApplicationStatus expected,
                      @Param("next") ApplicationStatus next, @Param("now") Instant now);
}

interface LoanJpaRepository extends JpaRepository<LoanEntity, UUID> {

    Optional<LoanEntity> findByApplicationId(UUID applicationId);

    List<LoanEntity> findByCustomerIdOrderByCreatedAtDesc(UUID customerId);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update LoanEntity l
            set l.status = :next, l.updatedAt = :now, l.version = l.version + 1
            where l.id = :id and l.status = :expected
            """)
    int advanceStatus(@Param("id") UUID id, @Param("expected") LoanStatus expected,
                      @Param("next") LoanStatus next, @Param("now") Instant now);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update LoanEntity l
            set l.status = :next, l.ledgerEntryId = :entryId, l.disbursedAt = :disbursedAt,
                l.updatedAt = :now, l.version = l.version + 1
            where l.id = :id and l.status = :expected
            """)
    int activate(@Param("id") UUID id, @Param("expected") LoanStatus expected,
                 @Param("next") LoanStatus next, @Param("entryId") UUID entryId,
                 @Param("disbursedAt") Instant disbursedAt, @Param("now") Instant now);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update LoanEntity l
            set l.status = :next, l.failureReason = :reason, l.updatedAt = :now,
                l.version = l.version + 1
            where l.id = :id and l.status = :expected
            """)
    int failDisbursement(@Param("id") UUID id, @Param("expected") LoanStatus expected,
                         @Param("next") LoanStatus next, @Param("reason") String reason,
                         @Param("now") Instant now);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update LoanEntity l
            set l.status = :next, l.closedAt = :now, l.updatedAt = :now, l.version = l.version + 1
            where l.id = :id and l.status = :expected
            """)
    int close(@Param("id") UUID id, @Param("expected") LoanStatus expected,
              @Param("next") LoanStatus next, @Param("now") Instant now);

    /**
     * Reduces outstanding principal without reading it first. Expressed as a relative
     * decrement so two concurrent repayments cannot lose one another's effect, which a
     * read-modify-write would allow. The floor guard stops it going negative.
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update LoanEntity l
            set l.outstandingPrincipalMinor = l.outstandingPrincipalMinor - :amount,
                l.updatedAt = :now, l.version = l.version + 1
            where l.id = :id and l.outstandingPrincipalMinor >= :amount
            """)
    int reduceOutstanding(@Param("id") UUID id, @Param("amount") long amount,
                          @Param("now") Instant now);

    @Query("""
            select l from LoanEntity l
            where l.status = :parked and l.updatedAt < :idleSince
            order by l.updatedAt asc
            """)
    List<LoanEntity> findResumable(@Param("parked") LoanStatus parked,
                                   @Param("idleSince") Instant idleSince, Pageable pageable);

    @Query("select coalesce(sum(l.outstandingPrincipalMinor), 0) from LoanEntity l "
            + "where l.status in (:active)")
    long sumOutstanding(@Param("active") List<LoanStatus> active);

    /**
     * Loans whose stored schedule no longer sums to their principal.
     *
     * <p>Should always return nothing: the calculator guarantees the sum at generation
     * time. This exists because an invariant checked only at birth is not enforced — a
     * bad migration or a manual UPDATE can break it years later.
     */
    @Query("""
            select l.id from LoanEntity l
            where (select coalesce(sum(i.principalMinor), 0) from InstallmentEntity i
                   where i.loanId = l.id) <> l.principalMinor
            """)
    List<UUID> findScheduleDrift(Pageable pageable);
}

interface InstallmentJpaRepository extends JpaRepository<InstallmentEntity, UUID> {

    List<InstallmentEntity> findByLoanIdOrderBySequenceNoAsc(UUID loanId);

    @Query("""
            select i from InstallmentEntity i
            where i.loanId = :loanId and i.status <> :paid
            order by i.sequenceNo asc
            """)
    List<InstallmentEntity> findOpen(@Param("loanId") UUID loanId,
                                     @Param("paid") InstallmentStatus paid, Pageable pageable);

    /**
     * Applies a payment with a CAS on the expected status. {@code paidMinor} is
     * incremented rather than assigned, so a concurrent partial payment cannot be lost.
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update InstallmentEntity i
            set i.paidMinor = i.paidMinor + :amount, i.status = :next, i.paidAt = :paidAt,
                i.updatedAt = :paidAt, i.version = i.version + 1
            where i.id = :id and i.status = :expected and i.paidMinor + :amount <= i.totalMinor
            """)
    int applyPayment(@Param("id") UUID id, @Param("expected") InstallmentStatus expected,
                     @Param("next") InstallmentStatus next, @Param("amount") long amount,
                     @Param("paidAt") Instant paidAt);

    /**
     * Time-driven bulk transition. Naturally idempotent: a second run on the same day
     * moves zero rows, because the rows are no longer in the source status.
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update InstallmentEntity i
            set i.status = :to, i.updatedAt = :now, i.version = i.version + 1
            where i.status = :from and i.dueDate <= :onOrBefore
            """)
    int markInstallments(@Param("from") InstallmentStatus from, @Param("to") InstallmentStatus to,
                         @Param("onOrBefore") LocalDate onOrBefore, @Param("now") Instant now);

    @Query("""
            select i from InstallmentEntity i
            where i.status = :status and i.dueDate <= :date
            order by i.dueDate asc
            """)
    List<InstallmentEntity> findByStatusDue(@Param("status") InstallmentStatus status,
                                            @Param("date") LocalDate date, Pageable pageable);

    long countByStatus(InstallmentStatus status);
}

interface CreditLineJpaRepository extends JpaRepository<CreditLineEntity, UUID> {

    /**
     * Lines that still need charging for this date. The NOT EXISTS makes the batch
     * resumable: a crashed run picks up exactly where it stopped, because rows already
     * accrued are excluded by the same query that finds work.
     */
    @Query("""
            select l from CreditLineEntity l
            where l.status = 'ACTIVE' and l.drawnMinor > 0
              and not exists (select 1 from LineAccrualEntity a
                              where a.lineId = l.id and a.accrualDate = :accrualDate)
            order by l.id asc
            """)
    List<CreditLineEntity> findAccruable(@Param("accrualDate") LocalDate accrualDate,
                                         Pageable pageable);
}

interface LineAccrualJpaRepository extends JpaRepository<LineAccrualEntity, UUID> {

    /**
     * Idempotent insert without exceptions. Catching the duplicate-key violation instead
     * does not compose: by then the repository boundary has flagged the transaction
     * rollback-only and Postgres has aborted it, so the commit fails. Letting the
     * database answer "already accrued" without raising is what makes a batch rerun a
     * genuine no-op.
     *
     * @return 0 when this line was already charged for this date
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = """
            insert into line_accruals (id, line_id, accrual_date, interest_minor, created_at)
            values (:id, :lineId, :accrualDate, :interestMinor, :now)
            on conflict (line_id, accrual_date) do nothing
            """, nativeQuery = true)
    int insertIfAbsent(@Param("id") UUID id, @Param("lineId") UUID lineId,
                       @Param("accrualDate") LocalDate accrualDate,
                       @Param("interestMinor") long interestMinor, @Param("now") Instant now);
}

interface RepaymentJpaRepository extends JpaRepository<RepaymentEntity, UUID> {

    Optional<RepaymentEntity> findByIdempotencyKey(String idempotencyKey);
}

interface CardJpaRepository extends JpaRepository<CardEntity, UUID> {

    List<CardEntity> findByCustomerId(UUID customerId);
}
// Outbox persistence lives in the shared platform-outbox module.
