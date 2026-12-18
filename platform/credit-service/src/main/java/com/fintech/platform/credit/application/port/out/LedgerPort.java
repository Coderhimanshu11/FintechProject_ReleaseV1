package com.fintech.platform.credit.application.port.out;

import java.util.UUID;

/**
 * Credit's only route to money. Every posting carries a <em>deterministic</em>
 * {@code entryRef} derived from the business fact ({@code loan-{id}-disb},
 * {@code loan-{id}-emi-{seq}}), so a re-drive after an unknown outcome replays inside the
 * ledger instead of double-posting.
 *
 * <p>The exception split is the contract that makes the saga safe: {@code Rejected} means
 * the ledger decided, {@code Unavailable} means nobody knows. They are handled in
 * opposite ways and must never be collapsed into one type.
 */
public interface LedgerPort {

    /** Moves {@code amountMinor} from {@code sourceAccountId} to {@code destinationAccountId}. */
    LedgerReceipt post(PostingRequest request)
            throws LedgerRejectedException, LedgerUnavailableException;

    record PostingRequest(String entryRef, String idempotencyKey, UUID sourceAccountId,
                          UUID destinationAccountId, long amountMinor, String currency,
                          String description) {
    }

    record LedgerReceipt(UUID entryId) {
    }

    /** A definitive business rejection — insufficient funds, frozen account. Never retry. */
    class LedgerRejectedException extends RuntimeException {
        private final String code;

        public LedgerRejectedException(String code, String message) {
            super(message);
            this.code = code;
        }

        public String code() {
            return code;
        }
    }

    /** Timeout, 5xx, or open circuit. The outcome is unknown: park, never blind-retry. */
    class LedgerUnavailableException extends RuntimeException {
        public LedgerUnavailableException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
