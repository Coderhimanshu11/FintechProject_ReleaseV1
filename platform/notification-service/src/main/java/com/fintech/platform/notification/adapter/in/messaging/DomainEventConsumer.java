package com.fintech.platform.notification.adapter.in.messaging;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fintech.platform.notification.application.port.out.ProcessedEventPort;
import com.fintech.platform.notification.application.service.NotificationFactory;
import com.fintech.platform.notification.domain.model.NotificationChannel;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Turns domain events from every producing service into notifications.
 *
 * <p>Consumer groups are per source topic so a poison message in credit events cannot
 * stall payment notifications — they fail independently, which is worth the extra
 * consumer.
 *
 * <p>An unrecognised event type is <strong>ignored, not dead-lettered</strong>. This
 * service subscribes to topics that other teams keep adding types to; dead-lettering
 * everything unknown would page the on-call every time somebody ships a feature.
 */
@Component
public class DomainEventConsumer {

    private static final Logger log = LoggerFactory.getLogger(DomainEventConsumer.class);

    /**
     * Event type to template key. Types absent from this map produce no notification,
     * which is the correct default: not every domain event is worth interrupting a
     * human for.
     */
    private static final Set<String> NOTIFIABLE = Set.of(
            "payment.completed", "payment.failed",
            "credit.loan.approved", "credit.loan.rejected", "credit.loan.disbursed",
            "credit.installment.due", "credit.loan.overdue",
            "identity.token.reuse",
            "customer.kyc_verified",
            "customer.kyc.approved"
    );

    private final NotificationFactory factory;
    private final ProcessedEventPort processedEvents;
    private final ObjectMapper objectMapper;
    private final Clock clock;
    private final MeterRegistry meterRegistry;

    public DomainEventConsumer(NotificationFactory factory, ProcessedEventPort processedEvents,
                               ObjectMapper objectMapper, Clock clock,
                               MeterRegistry meterRegistry) {
        this.factory = factory;
        this.processedEvents = processedEvents;
        this.objectMapper = objectMapper;
        this.clock = clock;
        this.meterRegistry = meterRegistry;
    }

    @KafkaListener(topics = "${notification.topics.payments}", groupId = "notif-payments")
    public void onPaymentEvent(String message) throws Exception {
        handle(message, "notif-payments");
    }

    @KafkaListener(topics = "${notification.topics.credit}", groupId = "notif-credit")
    public void onCreditEvent(String message) throws Exception {
        handle(message, "notif-credit");
    }

    @KafkaListener(topics = "${notification.topics.customers}", groupId = "notif-customers")
    public void onCustomerEvent(String message) throws Exception {
        handle(message, "notif-customers");
    }

    private void handle(String message, String consumer) throws Exception {
        JsonNode envelope = objectMapper.readTree(message);

        String type = envelope.path("type").asText(null);
        if (type == null || !NOTIFIABLE.contains(type)) {
            return;
        }

        UUID eventId = UUID.fromString(envelope.get("eventId").asText());

        JsonNode payload = envelope.path("payload");
        UUID recipientId = recipientOf(payload);

        if (recipientId == null) {
            log.debug("Event {} of type {} carries no recipient", eventId, type);
            return;
        }

        if (!processedEvents.claim(eventId, consumer, clock.instant())) {
            meterRegistry.counter(
                    "notification_events_duplicate_total",
                    "consumer", consumer
            ).increment();
            return;
        }

        Map<String, String> values = flatten(payload);

        factory.createFor(
                eventId, recipientId, NotificationChannel.EMAIL, type, values
        );

        factory.createFor(
                eventId, recipientId, NotificationChannel.IN_APP, type, values
        );

        meterRegistry.counter(
                "notification_events_consumed_total",
                "consumer", consumer
        ).increment();

        log.debug("Notified on event {} of type {}", eventId, type);
    }

    /**
     * Different producers name the customer differently; try each known field.
     */
    private static UUID recipientOf(JsonNode payload) {
        for (String field : new String[]{"recipientId", "userId", "customerId"}) {
            JsonNode node = payload.get(field);

            if (node != null && !node.isNull()) {
                return UUID.fromString(node.asText());
            }
        }

        return null;
    }

    /**
     * Flattens the payload's scalar fields into template values. Money stays in minor
     * units here — formatting is a presentation concern and belongs in the template, not
     * in a conversion that would reintroduce floating point.
     */
    private static Map<String, String> flatten(JsonNode payload) {
        Map<String, String> values = new HashMap<>();
        payload.fieldNames().forEachRemaining(field -> {
            JsonNode node = payload.get(field);
            if (node != null && node.isValueNode()) {
                values.put(field, node.asText());
            }
        });
        // Templates say {{amount}}; events say amountMinor or principalMinor.
        alias(values, "amount", "amountMinor", "principalMinor", "totalMinor");
        alias(values, "emi", "emiMinor");
        alias(values, "reason", "failureReason", "decisionReason", "reasonCode");
        return values;
    }

    private static void alias(Map<String, String> values, String target, String... sources) {
        if (values.containsKey(target)) {
            return;
        }
        for (String source : sources) {
            if (values.containsKey(source)) {
                values.put(target, values.get(source));
                return;
            }
        }
    }

    @KafkaListener(topics = "${notification.topics.kyc}", groupId = "notif-kyc")
    public void onKycEvent(String message) throws Exception {
        handle(message, "notif-kyc");
    }

}
