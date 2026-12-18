package org.example.fintech.dto.response;

import java.math.BigDecimal;
import java.util.List;

/** Rule-based 90-day spending summary across all of the caller's accounts. */
public record SpendingInsightsResponse(
        BigDecimal totalInflow,
        BigDecimal totalOutflow,
        BigDecimal net,
        String currency,
        List<MonthlyFlow> monthly,
        List<TypeTotal> outflowByType,
        List<TransactionResponse> topOutgoing,
        List<String> tips
) {
    public record MonthlyFlow(String month, BigDecimal inflow, BigDecimal outflow) {
    }

    public record TypeTotal(String type, BigDecimal total) {
    }
}
