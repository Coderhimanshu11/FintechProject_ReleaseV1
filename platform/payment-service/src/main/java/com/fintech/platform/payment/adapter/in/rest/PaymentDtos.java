package com.fintech.platform.payment.adapter.in.rest;

import com.fintech.platform.payment.application.port.in.InitiatePaymentUseCase.InitiatePaymentCommand;
import com.fintech.platform.payment.application.port.in.PaymentQueries.PaymentPage;
import com.fintech.platform.payment.application.port.in.PaymentView;
import com.fintech.platform.payment.domain.model.PaymentStatus;
import com.fintech.platform.payment.domain.model.PaymentType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

final class PaymentDtos {

    private PaymentDtos() {
    }

    record InitiatePaymentRequest(
            @NotNull PaymentType type,
            UUID sourceAccountId,
            UUID destinationAccountId,
            @Positive long amountMinor,
            @NotBlank @Size(min = 3, max = 3) String currency,
            @Size(max = 255) String description
    ) {
        InitiatePaymentCommand toCommand(String idempotencyKey, String requestedBy) {
            return new InitiatePaymentCommand(idempotencyKey, type, sourceAccountId,
                    destinationAccountId, amountMinor, currency, description, requestedBy);
        }
    }

    record PaymentResponse(
            UUID id,
            PaymentType type,
            PaymentStatus status,
            UUID sourceAccountId,
            UUID destinationAccountId,
            long amountMinor,
            String currency,
            String description,
            String failureReason,
            UUID ledgerEntryId,
            Instant createdAt,
            Instant updatedAt
    ) {
        static PaymentResponse from(PaymentView view) {
            return new PaymentResponse(view.id(), view.type(), view.status(),
                    view.sourceAccountId(), view.destinationAccountId(), view.amountMinor(),
                    view.currency(), view.description(), view.failureReason(),
                    view.ledgerEntryId(), view.createdAt(), view.updatedAt());
        }
    }

    record PaymentPageResponse(List<PaymentResponse> payments, int page, int size,
                               long totalElements) {
        static PaymentPageResponse from(PaymentPage paymentPage) {
            return new PaymentPageResponse(paymentPage.payments().stream()
                    .map(PaymentResponse::from).toList(),
                    paymentPage.page(), paymentPage.size(), paymentPage.totalElements());
        }
    }
}
