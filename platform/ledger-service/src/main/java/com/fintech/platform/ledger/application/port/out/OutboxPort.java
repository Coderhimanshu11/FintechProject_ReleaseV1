package com.fintech.platform.ledger.application.port.out;

import java.time.Instant;
import java.util.List;

public interface OutboxPort {

    /**
     * Appends events to the transactional outbox — same DB transaction as the state
     * change, published to Kafka asynchronously by the relay (at-least-once).
     */
    void append(List<OutboxMessage> messages);

    record OutboxMessage(String aggregateId, String eventType, int eventVersion,
                         Object payload, Instant occurredAt) {
    }
}
