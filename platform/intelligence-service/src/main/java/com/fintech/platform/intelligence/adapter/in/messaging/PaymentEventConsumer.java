package com.fintech.platform.intelligence.adapter.in.messaging;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fintech.platform.intelligence.application.port.out.FeatureStorePort;
import com.fintech.platform.intelligence.application.port.out.ProcessedEventPort;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

/**
 * Builds the feature store from completed payments — the asynchronous half of the
 * two-speed design.
 *
 * <p>Kafka delivers at least once, so every message is gated on a
 * {@link ProcessedEventPort} claim: the first delivery wins, later ones are counted and
 * dropped. Without that, a redelivery would inflate velocity counters and start
 * rejecting legitimate payments — a fraud engine that fabricates its own evidence.
 */
@Component
public class PaymentEventConsumer {

    private static final Logger log = LoggerFactory.getLogger(PaymentEventConsumer.class);
    private static final String CONSUMER_NAME = "intel-features";
    private static final String COMPLETED_TYPE = "payment.completed";

    private final FeatureStorePort features;
    private final ProcessedEventPort processedEvents;
    private final ObjectMapper objectMapper;
    private final Clock clock;
    private final MeterRegistry meterRegistry;

    public PaymentEventConsumer(FeatureStorePort features, ProcessedEventPort processedEvents,
                                ObjectMapper objectMapper, Clock clock,
                                MeterRegistry meterRegistry) {
        this.features = features;
        this.processedEvents = processedEvents;
        this.objectMapper = objectMapper;
        this.clock = clock;
        this.meterRegistry = meterRegistry;
    }

    @KafkaListener(topics = "${intelligence.topics.payments}", groupId = CONSUMER_NAME)
    public void onPaymentEvent(String message) throws Exception {
        JsonNode envelope = objectMapper.readTree(message);
        UUID eventId = UUID.fromString(envelope.get("eventId").asText());
        String type = envelope.get("type").asText();

        if (!COMPLETED_TYPE.equals(type)) {
            return; // failed payments moved no money and must not shape behaviour
        }
        if (!processedEvents.claim(eventId, CONSUMER_NAME, clock.instant())) {
            meterRegistry.counter("intel_events_duplicate_total", "consumer", CONSUMER_NAME)
                    .increment();
            return;
        }

        JsonNode payload = envelope.get("payload");
        UUID sourceAccountId = optionalUuid(payload, "sourceAccountId");
        if (sourceAccountId == null) {
            return;
        }
        features.recordPayment(sourceAccountId, optionalUuid(payload, "destinationAccountId"),
                payload.get("amountMinor").asLong(), clock.instant());
        meterRegistry.counter("intel_events_consumed_total", "consumer", CONSUMER_NAME)
                .increment();
        log.debug("Features updated from payment {}", payload.get("paymentId").asText());
    }

    private static UUID optionalUuid(JsonNode payload, String field) {
        JsonNode node = payload.get(field);
        return node == null || node.isNull() ? null : UUID.fromString(node.asText());
    }
}
