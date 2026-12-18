package com.fintech.platform.credit.application.port.in;

import com.fintech.platform.credit.domain.model.LoanStatus;

import java.time.Instant;
import java.util.UUID;

/**
 * The loan as the application layer sees it. A read model, not the JPA entity: exposing
 * the entity would let a controller mutate persistent state by accident and would tie
 * every consumer to the storage schema.
 */
public record LoanView(UUID id, UUID applicationId, UUID customerId, UUID disbursementAccountId,
                       long principalMinor, String currency, int annualRateBp, int termMonths,
                       long emiMinor, long outstandingPrincipalMinor, LoanStatus status,
                       String ledgerEntryRef, UUID ledgerEntryId, Instant disbursedAt,
                       Instant createdAt, Instant updatedAt) {
}
