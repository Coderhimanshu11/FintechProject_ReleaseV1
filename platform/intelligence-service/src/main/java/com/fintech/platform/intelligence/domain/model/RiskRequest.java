package com.fintech.platform.intelligence.domain.model;

import java.time.Instant;
import java.util.UUID;

public record RiskRequest(
        UUID paymentId,
        UUID accountId,
        UUID counterpartyAccountId,
        long amountMinor,
        String currency,
        Instant requestedAt
) {
}
