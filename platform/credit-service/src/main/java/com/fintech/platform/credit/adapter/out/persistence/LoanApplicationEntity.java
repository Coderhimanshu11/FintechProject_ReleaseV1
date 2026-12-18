package com.fintech.platform.credit.adapter.out.persistence;

import com.fintech.platform.credit.application.port.in.ApplicationView;
import com.fintech.platform.credit.domain.model.ApplicationStatus;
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
@Table(name = "loan_applications")
class LoanApplicationEntity {

    @Id
    private UUID id;

    @Column(name = "idempotency_key", nullable = false, updatable = false)
    private String idempotencyKey;

    @Column(name = "customer_id", nullable = false, updatable = false)
    private UUID customerId;

    @Column(name = "principal_minor", nullable = false, updatable = false)
    private long principalMinor;

    @Column(nullable = false, updatable = false, length = 3)
    private String currency;

    @Column(name = "term_months", nullable = false, updatable = false)
    private int termMonths;

    @Column(name = "annual_rate_bp", nullable = false, updatable = false)
    private int annualRateBp;

    @Column(name = "proposed_emi_minor", nullable = false, updatable = false)
    private long proposedEmiMinor;

    // STRING, never ORDINAL: an ordinal makes the meaning of stored rows depend on the
    // declaration order of a Java enum, so inserting a constant silently rewrites history.
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 24)
    private ApplicationStatus status;

    @Column(name = "decision_reason_code", length = 64)
    private String decisionReasonCode;

    @Column(name = "decision_reason", length = 255)
    private String decisionReason;

    @Column(name = "risk_score")
    private Integer riskScore;

    @Column(name = "requested_by", nullable = false, updatable = false, length = 128)
    private String requestedBy;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    @Column(name = "version")
    private long version;

    protected LoanApplicationEntity() {
        // JPA
    }

    LoanApplicationEntity(UUID id, String idempotencyKey, UUID customerId, long principalMinor,
                          String currency, int termMonths, int annualRateBp, long proposedEmiMinor,
                          ApplicationStatus status, String requestedBy, Instant now) {
        this.id = id;
        this.idempotencyKey = idempotencyKey;
        this.customerId = customerId;
        this.principalMinor = principalMinor;
        this.currency = currency;
        this.termMonths = termMonths;
        this.annualRateBp = annualRateBp;
        this.proposedEmiMinor = proposedEmiMinor;
        this.status = status;
        this.requestedBy = requestedBy;
        this.createdAt = now;
        this.updatedAt = now;
    }

    UUID id() {
        return id;
    }

    ApplicationView toView(UUID loanId) {
        return new ApplicationView(id, customerId, principalMinor, currency, termMonths,
                annualRateBp, status, decisionReasonCode, decisionReason, riskScore,
                proposedEmiMinor, loanId, createdAt, updatedAt);
    }
}
