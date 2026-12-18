package com.fintech.platform.ledger.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Typed configuration — no magic strings in code; every value has one home.
 * Event topics and relay tuning moved to {@code platform.outbox.*} (shared module).
 */
@ConfigurationProperties(prefix = "ledger")
public record LedgerProperties(Security security) {

    public record Security(boolean enabled) {
    }
}
