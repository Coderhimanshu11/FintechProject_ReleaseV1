package com.fintech.platform.credit.adapter.out.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/** An immutable record that a repayment was accepted, keyed by its idempotency key. */
@Entity
@Table(name = "repayments")
class RepaymentEntity {

    @Id
    private UUID id;

    @Column(name = "loan_id", nullable = false, updatable = false)
    private UUID loanId;

    @Column(name = "installment_id", nullable = false, updatable = false)
    private UUID installmentId;

    @Column(name = "idempotency_key", nullable = false, updatable = false, length = 64)
    private String idempotencyKey;

    @Column(name = "amount_minor", nullable = false, updatable = false)
    private long amountMinor;

    @Column(name = "source_account_id", nullable = false, updatable = false)
    private UUID sourceAccountId;

    @Column(name = "ledger_entry_ref", nullable = false, updatable = false, length = 64)
    private String ledgerEntryRef;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected RepaymentEntity() {
        // JPA
    }

    RepaymentEntity(UUID id, UUID loanId, UUID installmentId, String idempotencyKey,
                    long amountMinor, UUID sourceAccountId, String ledgerEntryRef, Instant now) {
        this.id = id;
        this.loanId = loanId;
        this.installmentId = installmentId;
        this.idempotencyKey = idempotencyKey;
        this.amountMinor = amountMinor;
        this.sourceAccountId = sourceAccountId;
        this.ledgerEntryRef = ledgerEntryRef;
        this.createdAt = now;
    }

    UUID loanId() {
        return loanId;
    }
}
