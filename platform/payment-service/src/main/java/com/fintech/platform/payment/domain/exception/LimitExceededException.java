package com.fintech.platform.payment.domain.exception;

public class LimitExceededException extends PaymentDomainException {

    public LimitExceededException(String message) {
        super(message);
    }
}
