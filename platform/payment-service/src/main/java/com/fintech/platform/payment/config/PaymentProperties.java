package com.fintech.platform.payment.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.UUID;

/** Typed configuration; no magic values in code. */
@ConfigurationProperties(prefix = "payment")
public record PaymentProperties(
        UUID suspenseAccountId,
        Recovery recovery,
        Limits limits,
        Idempotency idempotency,
        Ledger ledger,
        Risk risk,
        Security security
) {

    /**
     * {@code failOpenBelowMinor} is the business's stated risk appetite when the risk
     * engine is unavailable: payments at or below it proceed, larger ones fail closed.
     */
    public record Risk(boolean enabled, String baseUrl, long connectTimeoutMs,
                       long readTimeoutMs, long failOpenBelowMinor) {
    }

    public record Recovery(long pollIntervalMs, long stuckAfterMs, int batchSize) {
    }

    public record Limits(long maxPerPaymentMinor, long dailyCapMinor) {
    }

    public record Idempotency(long ttlHours) {
    }

    public record Ledger(String baseUrl, long connectTimeoutMs, long readTimeoutMs) {
    }

    /**
     * {@code enabled} activates the resource-server chain for inbound requests and
     * client-credentials propagation for outbound ledger calls.
     */
    public record Security(boolean enabled, String identityBaseUrl, String clientId,
                           String clientSecret) {
    }
}
