package com.fintech.platform.payment.domain.exception;

public class PaymentDomainException extends RuntimeException {

    public PaymentDomainException(String message) {
        super(message);
    }
}
