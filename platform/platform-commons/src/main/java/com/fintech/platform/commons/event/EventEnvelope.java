package com.fintech.platform.commons.event;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Canonical envelope for every domain event on the platform.
 *
 * <p>Kafka delivery is at-least-once, so consumers deduplicate on {@link #eventId}.
 * {@link #aggregateId} is the Kafka partition key — ordering is guaranteed only per
 * aggregate. {@link #type} + {@link #version} identify the payload schema; breaking
 * changes require a new version, additive changes do not. {@link #traceparent} carries
 * W3C trace context so a business flow is traceable across service and broker hops.
 *
 * @param <T> payload type — a versioned, immutable record owned by the producing service
 */
public record EventEnvelope<T>(
        UUID eventId,
        String aggregateId,
        String type,
        int version,
        Instant occurredAt,
        String traceparent,
        T payload
) {

    public EventEnvelope {
        Objects.requireNonNull(eventId, "eventId must not be null");
        Objects.requireNonNull(aggregateId, "aggregateId must not be null");
        Objects.requireNonNull(type, "type must not be null");
        Objects.requireNonNull(occurredAt, "occurredAt must not be null");
        Objects.requireNonNull(payload, "payload must not be null");
        if (version < 1) {
            throw new IllegalArgumentException("version must be >= 1");
        }
    }

    public static <T> EventEnvelope<T> of(String aggregateId, String type, int version,
                                          String traceparent, T payload) {
        return new EventEnvelope<>(UUID.randomUUID(), aggregateId, type, version,
                Instant.now(), traceparent, payload);
    }
}
