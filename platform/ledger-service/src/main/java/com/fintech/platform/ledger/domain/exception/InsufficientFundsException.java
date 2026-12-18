package com.fintech.platform.ledger.domain.exception;

public class InsufficientFundsException extends LedgerDomainException {

    public InsufficientFundsException(String accountNumber) {
        super("Insufficient funds on account " + accountNumber);
    }
}
