package com.fintech.platform.ledger.domain.exception;

public class DuplicateEntryRefException extends LedgerDomainException {

    public DuplicateEntryRefException(String entryRef) {
        super("entry_ref already used with a different idempotency key: " + entryRef);
    }
}
