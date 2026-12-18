package org.example.fintech.dto.response;

import org.example.fintech.model.TransactionRecord;

/**
 * Wraps a transaction result with a flag telling the controller whether this
 * was a fresh execution (201) or an idempotent replay of a previous request (200).
 */
public record TransactionResult(TransactionResponse response, boolean replay) {

    public static TransactionResult fresh(TransactionRecord txn) {
        return new TransactionResult(TransactionResponse.from(txn), false);
    }

    public static TransactionResult replayed(TransactionRecord txn) {
        return new TransactionResult(TransactionResponse.from(txn), true);
    }
}
