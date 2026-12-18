package org.example.fintech.dto.response;

import java.math.BigDecimal;

public record EmiScheduleEntryResponse(
        int installmentNo,
        BigDecimal payment,
        BigDecimal principalComponent,
        BigDecimal interestComponent,
        BigDecimal remainingBalance,
        boolean paid
) {
}
