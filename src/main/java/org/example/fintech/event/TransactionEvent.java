package org.example.fintech.event;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public record TransactionEvent(
        String reference,
        String type,
        String sourceAccountNumber,
        String destinationAccountNumber,
        BigDecimal amount,
        String currency,
        Long sourceUserId,
        Long destinationUserId,
        LocalDateTime occurredAt
) {
}
