package com.fintech.platform.intelligence.domain.rules;

import com.fintech.platform.intelligence.domain.model.AccountFeatures;
import com.fintech.platform.intelligence.domain.model.RiskRequest;
import com.fintech.platform.intelligence.domain.model.RuleOutcome;

import java.util.List;
import java.util.Optional;

/**
 * The rule catalogue. Each is small enough to read in one sitting and to defend to a
 * regulator; the scores are additive and tuned so that no single moderate signal blocks
 * a payment, but a combination does.
 */
public final class Rules {

    private Rules() {
    }

    public static List<FraudRule> standard(RuleThresholds thresholds) {
        return List.of(
                new VelocityCountRule(thresholds),
                new VelocityAmountRule(thresholds),
                new LargeAmountRule(thresholds),
                new AmountAnomalyRule(thresholds),
                new FirstTimeCounterpartyRule(),
                new NewAccountRule());
    }

    /** Burst of payments in an hour — the classic card-testing / account-takeover shape. */
    record VelocityCountRule(RuleThresholds thresholds) implements FraudRule {
        @Override
        public String name() {
            return "VELOCITY_COUNT";
        }

        @Override
        public Optional<RuleOutcome> evaluate(RiskRequest request, AccountFeatures features) {
            if (features.paymentsLastHour() < thresholds.velocityCountPerHour()) {
                return Optional.empty();
            }
            return Optional.of(RuleOutcome.triggered(name(), 40,
                    "%d payments in the last hour (threshold %d)".formatted(
                            features.paymentsLastHour(), thresholds.velocityCountPerHour())));
        }
    }

    /** Value drained per hour, independent of how many payments it took. */
    record VelocityAmountRule(RuleThresholds thresholds) implements FraudRule {
        @Override
        public String name() {
            return "VELOCITY_AMOUNT";
        }

        @Override
        public Optional<RuleOutcome> evaluate(RiskRequest request, AccountFeatures features) {
            long projected = features.amountLastHourMinor() + request.amountMinor();
            if (projected < thresholds.velocityAmountPerHourMinor()) {
                return Optional.empty();
            }
            return Optional.of(RuleOutcome.triggered(name(), 40,
                    "hourly outflow %d would reach %d (threshold %d)".formatted(
                            features.amountLastHourMinor(), projected,
                            thresholds.velocityAmountPerHourMinor())));
        }
    }

    /** Absolute size — big payments deserve scrutiny regardless of history. */
    record LargeAmountRule(RuleThresholds thresholds) implements FraudRule {
        @Override
        public String name() {
            return "LARGE_AMOUNT";
        }

        @Override
        public Optional<RuleOutcome> evaluate(RiskRequest request, AccountFeatures features) {
            if (request.amountMinor() < thresholds.largeAmountMinor()) {
                return Optional.empty();
            }
            return Optional.of(RuleOutcome.triggered(name(), 30,
                    "amount %d at or above large-payment threshold %d".formatted(
                            request.amountMinor(), thresholds.largeAmountMinor())));
        }
    }

    /**
     * Wildly out of character for *this* account. Only meaningful once a baseline
     * exists, so it stays silent for new accounts — {@link NewAccountRule} covers those.
     */
    record AmountAnomalyRule(RuleThresholds thresholds) implements FraudRule {
        @Override
        public String name() {
            return "AMOUNT_ANOMALY";
        }

        @Override
        public Optional<RuleOutcome> evaluate(RiskRequest request, AccountFeatures features) {
            if (features.isNewAccount() || features.maxPaymentMinor() == 0) {
                return Optional.empty();
            }
            // Saturating multiply: a huge baseline must not overflow into a negative
            // threshold that would make every payment look anomalous.
            long baseline = features.maxPaymentMinor();
            int multiplier = thresholds.amountAnomalyMultiplier();
            long threshold = baseline > Long.MAX_VALUE / multiplier
                    ? Long.MAX_VALUE
                    : baseline * multiplier;
            if (request.amountMinor() < threshold) {
                return Optional.empty();
            }
            return Optional.of(RuleOutcome.triggered(name(), 35,
                    "amount %d is %dx the account's largest previous payment %d".formatted(
                            request.amountMinor(), thresholds.amountAnomalyMultiplier(),
                            features.maxPaymentMinor())));
        }
    }

    /** Never paid this counterparty before: cheap to compute, high signal. */
    record FirstTimeCounterpartyRule() implements FraudRule {
        @Override
        public String name() {
            return "FIRST_TIME_COUNTERPARTY";
        }

        @Override
        public Optional<RuleOutcome> evaluate(RiskRequest request, AccountFeatures features) {
            if (features.knownCounterparty() || request.counterpartyAccountId() == null) {
                return Optional.empty();
            }
            return Optional.of(RuleOutcome.triggered(name(), 20,
                    "first payment to counterparty " + request.counterpartyAccountId()));
        }
    }

    /** No history at all — absence of evidence is itself weak evidence here. */
    record NewAccountRule() implements FraudRule {
        @Override
        public String name() {
            return "NEW_ACCOUNT";
        }

        @Override
        public Optional<RuleOutcome> evaluate(RiskRequest request, AccountFeatures features) {
            if (!features.isNewAccount()) {
                return Optional.empty();
            }
            return Optional.of(RuleOutcome.triggered(name(), 15,
                    "account has no prior payment history"));
        }
    }
}
