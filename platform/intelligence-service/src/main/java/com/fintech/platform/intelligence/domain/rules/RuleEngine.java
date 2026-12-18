package com.fintech.platform.intelligence.domain.rules;

import com.fintech.platform.intelligence.domain.model.AccountFeatures;
import com.fintech.platform.intelligence.domain.model.RiskAssessment;
import com.fintech.platform.intelligence.domain.model.RiskDecision;
import com.fintech.platform.intelligence.domain.model.RiskRequest;
import com.fintech.platform.intelligence.domain.model.RuleOutcome;

import java.util.List;

/**
 * Evaluates every rule and sums their scores. Additive scoring (rather than
 * first-match-wins) means a payment is blocked by a <em>combination</em> of weak
 * signals — which is how real fraud presents — while any single moderate signal only
 * flags for review.
 */
public final class RuleEngine {

    private final List<FraudRule> rules;
    private final RuleThresholds thresholds;

    public RuleEngine(List<FraudRule> rules, RuleThresholds thresholds) {
        this.rules = List.copyOf(rules);
        this.thresholds = thresholds;
    }

    public RiskAssessment assess(RiskRequest request, AccountFeatures features) {
        List<RuleOutcome> triggered = rules.stream()
                .map(rule -> rule.evaluate(request, features))
                .flatMap(java.util.Optional::stream)
                .toList();
        int score = triggered.stream().mapToInt(RuleOutcome::score).sum();
        RiskDecision decision = score >= thresholds.rejectScore() ? RiskDecision.REJECT
                : score >= thresholds.reviewScore() ? RiskDecision.REVIEW
                : RiskDecision.APPROVE;
        return new RiskAssessment(request.paymentId(), request.accountId(), decision, score,
                triggered);
    }
}
