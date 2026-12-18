package com.fintech.platform.credit.domain.exception;

/** A repayment that cannot be applied — zero, negative, or against a settled loan. */
public class InvalidRepaymentException extends CreditDomainException {

    public InvalidRepaymentException(String message) {
        super(message);
    }
}
