package com.fintech.platform.credit.adapter.out.persistence;

import com.fintech.platform.credit.application.port.in.InstallmentView;
import com.fintech.platform.credit.domain.model.InstallmentStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

@Entity
@Table(name = "installments")
class InstallmentEntity {

    @Id
    private UUID id;

    @Column(name = "loan_id", nullable = false, updatable = false)
    private UUID loanId;

    @Column(name = "sequence_no", nullable = false, updatable = false)
    private int sequenceNo;

    @Column(name = "due_date", nullable = false, updatable = false)
    private LocalDate dueDate;

    // The generated split is immutable. Recomputing it later would let a change to the
    // rounding rule silently rewrite what a customer already agreed to.
    @Column(name = "principal_minor", nullable = false, updatable = false)
    private long principalMinor;

    @Column(name = "interest_minor", nullable = false, updatable = false)
    private long interestMinor;

    @Column(name = "total_minor", nullable = false, updatable = false)
    private long totalMinor;

    @Column(name = "paid_minor", nullable = false)
    private long paidMinor;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private InstallmentStatus status;

    @Column(name = "paid_at")
    private Instant paidAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    @Column(name = "version")
    private long version;

    protected InstallmentEntity() {
        // JPA
    }

    InstallmentEntity(UUID id, UUID loanId, int sequenceNo, LocalDate dueDate, long principalMinor,
                      long interestMinor, long totalMinor, Instant now) {
        this.id = id;
        this.loanId = loanId;
        this.sequenceNo = sequenceNo;
        this.dueDate = dueDate;
        this.principalMinor = principalMinor;
        this.interestMinor = interestMinor;
        this.totalMinor = totalMinor;
        this.paidMinor = 0L;
        this.status = InstallmentStatus.SCHEDULED;
        this.createdAt = now;
        this.updatedAt = now;
    }

    InstallmentView toView() {
        return new InstallmentView(id, loanId, sequenceNo, dueDate, principalMinor, interestMinor,
                totalMinor, paidMinor, status, paidAt);
    }
}
