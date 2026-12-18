package com.fintech.platform.ledger.domain.exception;

public class AccountNotFoundException extends LedgerDomainException {

    public AccountNotFoundException(String accountRef) {
        super("Ledger account not found: " + accountRef);
    }
}
