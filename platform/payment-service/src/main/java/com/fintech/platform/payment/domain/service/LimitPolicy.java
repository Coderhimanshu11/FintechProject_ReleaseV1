package com.fintech.platform.payment.domain.service;

import com.fintech.platform.payment.domain.exception.LimitExceededException;

/**
 * Transfer limits — a pure domain rule evaluated before the pivot. Values come from
 * configuration; the policy itself is deliberately framework-free and unit-testable.
 */
public record LimitPolicy(long maxPerPaymentMinor, long dailyCapMinor) {

    public LimitPolicy {
        if (maxPerPaymentMinor <= 0 || dailyCapMinor <= 0) {
            throw new IllegalArgumentException("Limits must be positive");
        }
    }

    /**
     * @param amountMinor     the requested payment amount
     * @param dailySpentMinor sum of the account's non-failed outflow today
     */
    public void ensureWithinLimits(long amountMinor, long dailySpentMinor) {
        if (amountMinor > maxPerPaymentMinor) {
            throw new LimitExceededException(
                    "Amount %d exceeds per-payment limit %d".formatted(amountMinor, maxPerPaymentMinor));
        }
        if (Math.addExact(dailySpentMinor, amountMinor) > dailyCapMinor) {
            throw new LimitExceededException(
                    "Daily outflow cap %d would be exceeded".formatted(dailyCapMinor));
        }
    }
}
