package com.fintech.platform.credit.domain.exception;

/** Terms that cannot produce a valid schedule. Always a 422, never a retry. */
public class InvalidLoanTermsException extends CreditDomainException {

    public InvalidLoanTermsException(String message) {
        super(message);
    }
}
