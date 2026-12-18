package com.fintech.platform.payment.domain.exception;

import java.util.UUID;

public class PaymentNotFoundException extends PaymentDomainException {

    public PaymentNotFoundException(UUID paymentId) {
        super("Payment not found: " + paymentId);
    }
}
