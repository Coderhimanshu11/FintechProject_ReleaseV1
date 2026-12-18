package com.fintech.platform.outbox;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Per-service outbox configuration. Each service names its own topic; the relay
 * mechanics are identical everywhere.
 */
@ConfigurationProperties(prefix = "platform.outbox")
public record OutboxProperties(
        String topic,
        String dlqTopic,
        long pollIntervalMs,
        int batchSize,
        int maxAttempts
) {

    public OutboxProperties {
        if (batchSize <= 0) {
            batchSize = 100;
        }
        if (maxAttempts <= 0) {
            maxAttempts = 10;
        }
        if (pollIntervalMs <= 0) {
            pollIntervalMs = 500;
        }
        if (dlqTopic == null || dlqTopic.isBlank()) {
            dlqTopic = topic + ".dlq";
        }
    }
}
