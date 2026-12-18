package com.fintech.platform.ledger.domain.exception;

public class UnbalancedEntryException extends LedgerDomainException {

    public UnbalancedEntryException(String message) {
        super(message);
    }
}
