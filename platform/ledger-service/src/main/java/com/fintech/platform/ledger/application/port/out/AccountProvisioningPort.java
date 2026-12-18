package com.fintech.platform.ledger.application.port.out;


import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface AccountProvisioningPort {

    boolean reserveIfAbsent(
            String provisioningKey,
            UUID customerId,
            String productCode,
            Instant createdAt);

    Optional<ProvisioningRecord> findByCustomerIdAndProductCode(
            UUID customerId,
            String productCode);

    void assignAccount(String provisioningKey, UUID accountId);

    record ProvisioningRecord(
            String provisioningKey,
            UUID customerId,
            String productCode,
            UUID accountId,
            Instant createdAt
    ) {
    }
}