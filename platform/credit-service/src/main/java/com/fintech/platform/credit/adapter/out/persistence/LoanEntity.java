package com.fintech.platform.credit.adapter.out.persistence;

import com.fintech.platform.credit.application.port.in.LoanView;
import com.fintech.platform.credit.domain.model.LoanStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "loans")
class LoanEntity {

    @Id
    private UUID id;

    @Column(name = "application_id", nullable = false, updatable = false)
    private UUID applicationId;

    @Column(name = "customer_id", nullable = false, updatable = false)
    private UUID customerId;

    @Column(name = "disbursement_account_id", nullable = false, updatable = false)
    private UUID disbursementAccountId;

    // The product terms are immutable for the life of the loan: a rate change next
    // quarter must never alter what an existing customer agreed to pay.
    @Column(name = "principal_minor", nullable = false, updatable = false)
    private long principalMinor;

    @Column(nullable = false, updatable = false, length = 3)
    private String currency;

    @Column(name = "annual_rate_bp", nullable = false, updatable = false)
    private int annualRateBp;

    @Column(name = "term_months", nullable = false, updatable = false)
    private int termMonths;

    @Column(name = "emi_minor", nullable = false, updatable = false)
    private long emiMinor;

    @Column(name = "outstanding_principal_minor", nullable = false)
    private long outstandingPrincipalMinor;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 24)
    private LoanStatus status;

    @Column(name = "ledger_entry_ref", nullable = false, updatable = false, length = 64)
    private String ledgerEntryRef;

    @Column(name = "ledger_entry_id")
    private UUID ledgerEntryId;

    @Column(name = "failure_reason", length = 255)
    private String failureReason;

    @Column(name = "disbursed_at")
    private Instant disbursedAt;

    @Column(name = "closed_at")
    private Instant closedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    @Column(name = "version")
    private long version;

    protected LoanEntity() {
        // JPA
    }

    LoanEntity(UUID id, UUID applicationId, UUID customerId, UUID disbursementAccountId,
               long principalMinor, String currency, int annualRateBp, int termMonths,
               long emiMinor, String ledgerEntryRef, Instant now) {
        this.id = id;
        this.applicationId = applicationId;
        this.customerId = customerId;
        this.disbursementAccountId = disbursementAccountId;
        this.principalMinor = principalMinor;
        this.currency = currency;
        this.annualRateBp = annualRateBp;
        this.termMonths = termMonths;
        this.emiMinor = emiMinor;
        // The customer owes the full principal from creation; the schedule describes
        // when it is repaid, not whether it is owed.
        this.outstandingPrincipalMinor = principalMinor;
        this.status = LoanStatus.PENDING_DISBURSEMENT;
        this.ledgerEntryRef = ledgerEntryRef;
        this.createdAt = now;
        this.updatedAt = now;
    }

    LoanView toView() {
        return new LoanView(id, applicationId, customerId, disbursementAccountId, principalMinor,
                currency, annualRateBp, termMonths, emiMinor, outstandingPrincipalMinor, status,
                ledgerEntryRef, ledgerEntryId, disbursedAt, createdAt, updatedAt);
    }
}
