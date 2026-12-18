package com.fintech.platform.payment.application.event;

import java.time.Instant;
import java.util.UUID;

/** Published contracts on {@code fintech.payments.v1}, key = payment id. */
public final class PaymentEvents {

    public static final String COMPLETED_TYPE = "payment.completed";
    public static final String FAILED_TYPE = "payment.failed";
    public static final int VERSION = 1;

    private PaymentEvents() {
    }

    public record PaymentCompleted(
            UUID paymentId,
            UUID recipientId,
            String type,
            UUID sourceAccountId,
            UUID destinationAccountId,
            long amountMinor,
            String currency,
            UUID ledgerEntryId,
            Instant occurredAt
    ) {
    }

    public record PaymentFailed(
            UUID paymentId,
            UUID recipientId,
            String type,
            UUID sourceAccountId,
            UUID destinationAccountId,
            long amountMinor,
            String currency,
            String reason,
            Instant occurredAt
    ) {
    }
}
