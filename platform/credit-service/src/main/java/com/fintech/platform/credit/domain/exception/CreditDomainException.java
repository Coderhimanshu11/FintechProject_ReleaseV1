package com.fintech.platform.credit.domain.exception;

/** Base type for every business-rule violation in this service. */
public abstract class CreditDomainException extends RuntimeException {

    protected CreditDomainException(String message) {
        super(message);
    }
}
