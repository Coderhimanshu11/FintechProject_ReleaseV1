package com.fintech.platform.ledger.domain.exception;

/** Base type for all ledger domain rule violations. */
public class LedgerDomainException extends RuntimeException {

    public LedgerDomainException(String message) {
        super(message);
    }
}
