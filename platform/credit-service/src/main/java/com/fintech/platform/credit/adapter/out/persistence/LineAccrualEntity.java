package com.fintech.platform.credit.adapter.out.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * One day's interest for one credit line.
 *
 * <p>Every field is {@code updatable = false}: an accrual is a historical fact. Correcting
 * one is a reversing entry, never an edit — the same discipline the ledger applies to
 * journal entries.
 */
@Entity
@Table(name = "line_accruals")
class LineAccrualEntity {

    @Id
    private UUID id;

    @Column(name = "line_id", nullable = false, updatable = false)
    private UUID lineId;

    @Column(name = "accrual_date", nullable = false, updatable = false)
    private LocalDate accrualDate;

    @Column(name = "interest_minor", nullable = false, updatable = false)
    private long interestMinor;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected LineAccrualEntity() {
        // JPA
    }

    LineAccrualEntity(UUID id, UUID lineId, LocalDate accrualDate, long interestMinor, Instant now) {
        this.id = id;
        this.lineId = lineId;
        this.accrualDate = accrualDate;
        this.interestMinor = interestMinor;
        this.createdAt = now;
    }
}
