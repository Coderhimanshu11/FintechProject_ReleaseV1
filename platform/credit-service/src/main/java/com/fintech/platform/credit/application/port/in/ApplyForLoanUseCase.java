package com.fintech.platform.credit.application.port.in;

import java.util.UUID;

public interface ApplyForLoanUseCase {

    ApplicationResult apply(ApplyCommand command);

    record ApplyCommand(String idempotencyKey, UUID customerId, long principalMinor,
                        String currency, int termMonths, String requestedBy) {
    }

    /**
     * @param replayed true when this call matched an earlier request and returned the
     *                 original outcome. Surfaced so the controller can answer 200 rather
     *                 than 201 — a replay did not create anything.
     */
    record ApplicationResult(ApplicationView application, boolean replayed) {
    }
}
