package com.fintech.platform.payment.application.port.out;

import com.fintech.platform.payment.application.port.in.PaymentView;

import java.util.UUID;

/**
 * The saga pivot. Implementations MUST post with idempotency key {@code pay-{paymentId}}
 * so a retry after an unknown outcome replays rather than double-posts.
 */
public interface LedgerPort {

    LedgerReceipt post(PaymentView payment) throws LedgerRejectedException, LedgerUnavailableException;

    record LedgerReceipt(UUID entryId) {
    }

    /** The ledger answered definitively with a business rejection — never retry. */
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

    /** Transport failure, 5xx, timeout, or open circuit — outcome unknown, park and recover. */
    class LedgerUnavailableException extends RuntimeException {
        public LedgerUnavailableException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
