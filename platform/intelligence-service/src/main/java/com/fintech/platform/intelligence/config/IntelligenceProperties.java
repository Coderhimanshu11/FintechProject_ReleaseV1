package com.fintech.platform.intelligence.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "intelligence")
public record IntelligenceProperties(Topics topics, Rules rules, Assistant assistant,
                                     Security security) {

    public record Topics(String payments, String ledgerEntries) {
    }

    /** Risk-team-tunable thresholds; changing these must never require a deploy. */
    public record Rules(int velocityCountPerHour, long velocityAmountPerHourMinor,
                        long largeAmountMinor, int amountAnomalyMultiplier,
                        int reviewScore, int rejectScore) {
    }

    public record Assistant(String apiKey, String model, int maxTokens) {
    }

    public record Security(boolean enabled) {
    }
}
