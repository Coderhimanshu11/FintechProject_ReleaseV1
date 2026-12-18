package com.fintech.platform.credit.adapter.out.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/** Local projection of a customer's borrowing eligibility, built from Kafka events. */
@Entity
@Table(name = "customer_profiles")
class CustomerProfileEntity {

    @Id
    @Column(name = "customer_id")
    private UUID customerId;

    @Column(name = "kyc_verified", nullable = false)
    private boolean kycVerified;

    @Column(name = "monthly_income_minor", nullable = false)
    private long monthlyIncomeMinor;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected CustomerProfileEntity() {
        // JPA
    }

    CustomerProfileEntity(UUID customerId, boolean kycVerified, long monthlyIncomeMinor,
                          Instant updatedAt) {
        this.customerId = customerId;
        this.kycVerified = kycVerified;
        this.monthlyIncomeMinor = monthlyIncomeMinor;
        this.updatedAt = updatedAt;
    }

    boolean kycVerified() {
        return kycVerified;
    }

    long monthlyIncomeMinor() {
        return monthlyIncomeMinor;
    }

    void apply(boolean verified, long incomeMinor, Instant now) {
        this.kycVerified = verified;
        if (incomeMinor > 0L) {
            this.monthlyIncomeMinor = incomeMinor;
        }
        this.updatedAt = now;
    }
}
