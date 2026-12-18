package com.fintech.platform.intelligence.domain.rules;

/**
 * Every threshold in one place, injected rather than hard-coded, because these are the
 * numbers a risk team tunes weekly without a code change.
 */
public record RuleThresholds(
        int velocityCountPerHour,
        long velocityAmountPerHourMinor,
        long largeAmountMinor,
        int amountAnomalyMultiplier,
        int reviewScore,
        int rejectScore
) {

    public RuleThresholds {
        if (reviewScore >= rejectScore) {
            throw new IllegalArgumentException("reviewScore must be below rejectScore");
        }
    }
}
