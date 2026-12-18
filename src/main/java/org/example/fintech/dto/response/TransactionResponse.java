package org.example.fintech.dto.response;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import org.example.fintech.model.TransactionRecord;
import org.example.fintech.model.enums.TransactionStatus;
import org.example.fintech.model.enums.TransactionType;

public record TransactionResponse(
        String reference,
        TransactionType type,
        TransactionStatus status,
        String sourceAccountNumber,
        String destinationAccountNumber,
        BigDecimal amount,
        String currency,
        String description,
        LocalDateTime createdAt
) {
    public static TransactionResponse from(TransactionRecord txn) {
        return new TransactionResponse(
                txn.getReference(),
                txn.getType(),
                txn.getStatus(),
                txn.getSourceAccount() != null ? txn.getSourceAccount().getAccountNumber() : null,
                txn.getDestinationAccount() != null ? txn.getDestinationAccount().getAccountNumber() : null,
                txn.getAmount(),
                txn.getCurrency(),
                txn.getDescription(),
                txn.getCreatedAt());
    }
}
