package com.fintech.platform.credit.domain.exception;

import java.util.UUID;

public class LoanNotFoundException extends CreditDomainException {

    public LoanNotFoundException(UUID loanId) {
        super("loan not found: " + loanId);
    }
}
