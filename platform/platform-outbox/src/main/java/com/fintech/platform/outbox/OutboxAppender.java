package com.fintech.platform.outbox;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fintech.platform.commons.event.EventEnvelope;
import io.micrometer.tracing.Span;
import io.micrometer.tracing.Tracer;
import org.springframework.beans.factory.ObjectProvider;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Wraps payloads in the platform {@link EventEnvelope} and appends them to the outbox.
 * Callers must invoke this inside the transaction that performs the state change —
 * that is the whole guarantee: either both the state and the event land, or neither.
 */
public class OutboxAppender {

    private final OutboxRepository repository;
    private final ObjectMapper objectMapper;
    private final ObjectProvider<Tracer> tracerProvider;
    private final Clock clock;

    public OutboxAppender(OutboxRepository repository, ObjectMapper objectMapper,
                          ObjectProvider<Tracer> tracerProvider, Clock clock) {
        this.repository = repository;
        this.objectMapper = objectMapper;
        this.tracerProvider = tracerProvider;
        this.clock = clock;
    }

    public void append(String aggregateId, String eventType, int eventVersion, Object payload) {
        append(List.of(new PendingEvent(aggregateId, eventType, eventVersion, payload)));
    }

    public void append(List<PendingEvent> events) {
        Instant now = clock.instant();
        String traceparent = currentTraceparent();
        repository.saveAll(events.stream().map(event -> {
            EventEnvelope<Object> envelope = new EventEnvelope<>(UUID.randomUUID(),
                    event.aggregateId(), event.eventType(), event.eventVersion(), now,
                    traceparent, event.payload());
            return new OutboxRecord(event.aggregateId(), event.eventType(),
                    event.eventVersion(), toJson(envelope), now);
        }).toList());
    }

    public record PendingEvent(String aggregateId, String eventType, int eventVersion,
                               Object payload) {
    }

    private String toJson(EventEnvelope<Object> envelope) {
        try {
            return objectMapper.writeValueAsString(envelope);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Failed to serialize outbox event", e);
        }
    }

    /** Propagates W3C trace context across the broker hop so flows stay traceable. */
    private String currentTraceparent() {
        return Optional.ofNullable(tracerProvider.getIfAvailable())
                .map(Tracer::currentSpan)
                .map(Span::context)
                .map(ctx -> "00-%s-%s-01".formatted(ctx.traceId(), ctx.spanId()))
                .orElse(null);
    }
}
