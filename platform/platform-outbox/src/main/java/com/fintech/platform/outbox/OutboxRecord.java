package com.fintech.platform.outbox;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;

/**
 * A domain event awaiting publication, written in the same database transaction as the
 * state change that produced it. Each service owns its own {@code outbox} table in its
 * own database; only the shape and the relay logic are shared.
 */
@Entity
@Table(name = "outbox")
public class OutboxRecord {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "aggregate_id", nullable = false, length = 64)
    private String aggregateId;

    @Column(name = "event_type", nullable = false, length = 64)
    private String eventType;

    @Column(name = "event_version", nullable = false)
    private int eventVersion;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false)
    private String payload;

    @Column(nullable = false)
    private int attempts;

    @Column(name = "occurred_at", nullable = false)
    private Instant occurredAt;

    @Column(name = "published_at")
    private Instant publishedAt;

    @Column(name = "dead_lettered", nullable = false)
    private boolean deadLettered;

    protected OutboxRecord() {
    }

    OutboxRecord(String aggregateId, String eventType, int eventVersion, String payload,
                 Instant occurredAt) {
        this.aggregateId = aggregateId;
        this.eventType = eventType;
        this.eventVersion = eventVersion;
        this.payload = payload;
        this.occurredAt = occurredAt;
        this.attempts = 0;
        this.deadLettered = false;
    }

    public String getAggregateId() {
        return aggregateId;
    }

    public String getEventType() {
        return eventType;
    }

    public String getPayload() {
        return payload;
    }

    public int getAttempts() {
        return attempts;
    }

    void markPublished(Instant now) {
        this.publishedAt = now;
    }

    void recordFailedAttempt() {
        this.attempts++;
    }

    void markDeadLettered(Instant now) {
        this.deadLettered = true;
        this.publishedAt = now;
    }
}
