package com.fintech.platform.payment.application.port.in;

import com.fintech.platform.payment.domain.model.PaymentType;

import java.util.UUID;

public interface InitiatePaymentUseCase {

    PaymentResult initiate(InitiatePaymentCommand command);

    record InitiatePaymentCommand(
            String clientIdempotencyKey,
            PaymentType type,
            UUID sourceAccountId,
            UUID destinationAccountId,
            long amountMinor,
            String currency,
            String description,
            String requestedBy
    ) {
    }

    record PaymentResult(PaymentView payment, boolean replay) {
    }
}
