package com.fintech.platform.ledger.domain.exception;

/**
 * Raised by the persistence adapter when a uniqueness invariant is hit at write time —
 * the signal for the idempotent-replay recovery path (concurrent retries racing on the
 * same idempotency key) or for a business-reference conflict.
 */
public class DuplicateWriteException extends LedgerDomainException {

    public enum Kind {
        IDEMPOTENCY_KEY,
        ENTRY_REF
    }

    private final Kind kind;

    public DuplicateWriteException(Kind kind, String detail) {
        super("Duplicate write (" + kind + "): " + detail);
        this.kind = kind;
    }

    public Kind kind() {
        return kind;
    }
}
