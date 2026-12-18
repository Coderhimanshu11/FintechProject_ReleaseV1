package com.fintech.platform.credit.adapter.out.persistence;

import com.fintech.platform.credit.application.port.out.CreditStorePort.CreditLineRecord;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "credit_lines")
class CreditLineEntity {

    @Id
    private UUID id;

    @Column(name = "customer_id", nullable = false, updatable = false)
    private UUID customerId;

    @Column(name = "limit_minor", nullable = false)
    private long limitMinor;

    @Column(name = "drawn_minor", nullable = false)
    private long drawnMinor;

    @Column(name = "daily_rate_bp", nullable = false)
    private int dailyRateBp;

    @Column(nullable = false, updatable = false, length = 3)
    private String currency;

    @Column(nullable = false, length = 16)
    private String status;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected CreditLineEntity() {
        // JPA
    }

    CreditLineEntity(UUID id, UUID customerId, long limitMinor, int dailyRateBp, String currency,
                     Instant now) {
        this.id = id;
        this.customerId = customerId;
        this.limitMinor = limitMinor;
        this.drawnMinor = 0L;
        this.dailyRateBp = dailyRateBp;
        this.currency = currency;
        this.status = "ACTIVE";
        this.createdAt = now;
        this.updatedAt = now;
    }

    CreditLineRecord toRecord() {
        return new CreditLineRecord(id, customerId, limitMinor, drawnMinor, dailyRateBp, currency);
    }
}
