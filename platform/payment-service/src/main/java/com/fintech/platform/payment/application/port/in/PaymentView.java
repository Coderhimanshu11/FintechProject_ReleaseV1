package com.fintech.platform.payment.application.port.in;

import com.fintech.platform.payment.domain.model.PaymentStatus;
import com.fintech.platform.payment.domain.model.PaymentType;

import java.time.Instant;
import java.util.UUID;

/** Read model of a payment shared by use cases, queries, and adapters. */
public record PaymentView(
        UUID id,
        String clientIdempotencyKey,
        PaymentType type,
        UUID sourceAccountId,
        UUID destinationAccountId,
        long amountMinor,
        String currency,
        String description,
        PaymentStatus status,
        String failureReason,
        UUID ledgerEntryId,
        String requestedBy,
        Instant createdAt,
        Instant updatedAt
) {
}
