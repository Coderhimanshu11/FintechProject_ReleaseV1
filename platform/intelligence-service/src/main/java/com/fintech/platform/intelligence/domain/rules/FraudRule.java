package com.fintech.platform.intelligence.domain.rules;

import com.fintech.platform.intelligence.domain.model.AccountFeatures;
import com.fintech.platform.intelligence.domain.model.RiskRequest;
import com.fintech.platform.intelligence.domain.model.RuleOutcome;

import java.util.Optional;

/**
 * One named, deterministic signal. Rules are pure functions of (request, features) so
 * they run in microseconds, are unit-testable exhaustively, and produce the same verdict
 * on replay — which is what makes a decision auditable months later.
 */
public interface FraudRule {

    String name();

    Optional<RuleOutcome> evaluate(RiskRequest request, AccountFeatures features);
}
