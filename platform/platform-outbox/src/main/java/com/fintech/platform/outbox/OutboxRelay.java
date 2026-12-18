package com.fintech.platform.outbox;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Publishes pending outbox rows to Kafka. At-least-once by design: a crash between the
 * broker ack and the {@code published_at} update republishes on restart, and consumers
 * deduplicate on the envelope's {@code eventId}. Rows exceeding the retry budget are
 * shipped to the DLQ topic and excluded from further polling, so one poison message
 * cannot stall the whole backlog.
 */
public class OutboxRelay {

    private static final Logger log = LoggerFactory.getLogger(OutboxRelay.class);
    private static final long SEND_TIMEOUT_SECONDS = 10;

    private final OutboxRepository repository;
    private final KafkaTemplate<String, String> kafkaTemplate;
    private final OutboxProperties properties;
    private final Clock clock;

    public OutboxRelay(OutboxRepository repository, KafkaTemplate<String, String> kafkaTemplate,
                       OutboxProperties properties, Clock clock) {
        this.repository = repository;
        this.kafkaTemplate = kafkaTemplate;
        this.properties = properties;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${platform.outbox.poll-interval-ms:500}")
    @Transactional
    public void publishPending() {
        List<OutboxRecord> batch = repository.lockNextBatch(properties.batchSize());
        for (OutboxRecord row : batch) {
            try {
                kafkaTemplate.send(properties.topic(), row.getAggregateId(), row.getPayload())
                        .get(SEND_TIMEOUT_SECONDS, TimeUnit.SECONDS);
                row.markPublished(clock.instant());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            } catch (Exception e) {
                row.recordFailedAttempt();
                log.warn("Outbox publish failed for {} (attempt {}): {}",
                        row.getEventType(), row.getAttempts(), e.getMessage());
                if (row.getAttempts() >= properties.maxAttempts()) {
                    deadLetter(row);
                }
            }
        }
    }

    private void deadLetter(OutboxRecord row) {
        try {
            kafkaTemplate.send(properties.dlqTopic(), row.getAggregateId(), row.getPayload())
                    .get(SEND_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            row.markDeadLettered(clock.instant());
            log.error("Outbox row dead-lettered after {} attempts, aggregate {}",
                    row.getAttempts(), row.getAggregateId());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            log.error("DLQ publish also failed for aggregate {} — row stays in backlog",
                    row.getAggregateId(), e);
        }
    }
}
