package org.example.fintech.dto.request;

import jakarta.validation.constraints.Size;

/**
 * Payload for {@code POST /api/v1/loans/{id}/pay-emi}. The source account is
 * optional; when omitted the EMI is debited from the account the loan was
 * disbursed to.
 */
public record PayEmiRequest(
        @Size(max = 20) String sourceAccountNumber
) {
    public static PayEmiRequest defaults() {
        return new PayEmiRequest(null);
    }
}
