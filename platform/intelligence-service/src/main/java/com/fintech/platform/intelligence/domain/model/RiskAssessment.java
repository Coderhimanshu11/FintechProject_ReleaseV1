package com.fintech.platform.intelligence.domain.model;

import java.util.List;
import java.util.UUID;

public record RiskAssessment(
        UUID paymentId,
        UUID accountId,
        RiskDecision decision,
        int score,
        List<RuleOutcome> triggeredRules
) {

    public String reasonSummary() {
        return triggeredRules.isEmpty() ? "no rules triggered"
                : String.join("; ", triggeredRules.stream().map(RuleOutcome::detail).toList());
    }
}
