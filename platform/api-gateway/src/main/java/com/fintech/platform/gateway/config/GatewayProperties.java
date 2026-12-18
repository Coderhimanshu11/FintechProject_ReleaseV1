package com.fintech.platform.gateway.config;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.util.List;

/**
 * Edge configuration. Validated at startup so a malformed value fails the deployment
 * rather than the first customer request.
 */
@Validated
@ConfigurationProperties(prefix = "gateway")
public record GatewayProperties(@NotNull RateLimit rateLimit, @NotNull Cors cors,
                                @NotNull Downstream downstream) {

    public record RateLimit(
            /* Sustained requests per second per principal. */
            @Positive int replenishRate,
            /* Burst allowance — a token bucket, so short spikes are absorbed. */
            @Positive int burstCapacity,
            @Positive int requestedTokens) {
    }

    public record Cors(
            /*
             * Explicit allow-list, never "*". A wildcard with credentials is rejected by
             * browsers anyway, and a wildcard without them still invites abuse.
             */
            @NotEmpty List<String> allowedOrigins,
            @NotEmpty List<String> allowedMethods,
            @Positive long maxAgeSeconds) {
    }

    public record Downstream(
            /* Shorter than any sane client timeout, so the client sees a clean error. */
            @Positive long responseTimeoutMs,
            @Positive long connectTimeoutMs) {
    }
}
