package com.fintech.platform.ledger.adapter.out.persistence;


import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "account_provisioning")
class AccountProvisioningEntity {

    @Id
    @Column(name = "provisioning_key", nullable = false, length = 100)
    private String provisioningKey;

    @Column(name = "customer_id", nullable = false)
    private UUID customerId;

    @Column(name = "product_code", nullable = false, length = 32)
    private String productCode;

    @Column(name = "account_id")
    private UUID accountId;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected AccountProvisioningEntity() {
    }

    AccountProvisioningEntity(String provisioningKey, UUID customerId, String productCode, Instant createdAt) {
        this.provisioningKey = provisioningKey;
        this.customerId = customerId;
        this.productCode = productCode;
        this.createdAt = createdAt;
    }

    void assignAccount(UUID accountId) {
        if (this.accountId != null && !this.accountId.equals(accountId)) {
            throw new IllegalStateException("Provisioning record is already assigned to another account");
        }

        this.accountId = accountId;
    }

    String getProvisioningKey() {
        return provisioningKey;
    }

    UUID getCustomerId() {
        return customerId;
    }

    String getProductCode() {
        return productCode;
    }

    UUID getAccountId() {
        return accountId;
    }

    Instant getCreatedAt() {
        return createdAt;
    }
}