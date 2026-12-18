package com.fintech.platform.credit.adapter.in.messaging;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fintech.platform.credit.application.port.out.ProcessedEventPort;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.util.Set;
import java.util.UUID;

/**
 * Maintains credit's local view of who may borrow.
 *
 * <p>This is the asynchronous alternative to calling customer-service at decision time.
 * The trade is stated in the design (§23): credit accepts eventual consistency on KYC
 * status in exchange for not inheriting another service's availability on the lending
 * path.
 *
 * <p>Every message is gated on a {@link ProcessedEventPort} claim because Kafka delivers
 * at least once. A redelivered KYC event is harmless in isolation, but the discipline is
 * uniform across the platform on purpose — the day someone adds a financial event to this
 * listener, the protection is already in place rather than remembered.
 */
@Component
public class CustomerEventConsumer {

    private static final Logger log = LoggerFactory.getLogger(CustomerEventConsumer.class);

    private static final String CONSUMER_NAME = "credit-customer-projection";
    private static final String KYC_APPROVED = "customer.kyc_verified";
    private static final String KYC_REJECTED = "customer.kyc_rejected";
    private static final Set<String> HANDLED = Set.of(KYC_APPROVED, KYC_REJECTED);

    private final ProcessedEventPort projection;
    private final ObjectMapper objectMapper;
    private final Clock clock;
    private final MeterRegistry meterRegistry;

    public CustomerEventConsumer(ProcessedEventPort projection, ObjectMapper objectMapper,
                                 Clock clock, MeterRegistry meterRegistry) {
        this.projection = projection;
        this.objectMapper = objectMapper;
        this.clock = clock;
        this.meterRegistry = meterRegistry;
    }

    @KafkaListener(topics = "${credit.topics.customers}", groupId = CONSUMER_NAME)
    public void onCustomerEvent(String message) throws Exception {
        JsonNode envelope = objectMapper.readTree(message);
        String type = envelope.get("type").asText();
        if (!HANDLED.contains(type)) {
            return;
        }

        UUID eventId = UUID.fromString(envelope.get("eventId").asText());
        if (!projection.claim(eventId, CONSUMER_NAME, clock.instant())) {
            meterRegistry.counter("credit_events_duplicate_total", "consumer", CONSUMER_NAME)
                    .increment();
            return;
        }

        JsonNode payload = envelope.get("payload");
        UUID customerId = UUID.fromString(payload.get("customerId").asText());
        boolean verified = KYC_APPROVED.equals(type);

        projection.upsert(customerId, verified, incomeMinor(payload), clock.instant());
        meterRegistry.counter("credit_events_consumed_total", "consumer", CONSUMER_NAME)
                .increment();
        // customerId only — never a name, an address, or a document reference (design §14).
        log.debug("Customer projection updated: {} kycVerified={}", customerId, verified);
    }

    private static long incomeMinor(JsonNode payload) {
        JsonNode node = payload.get("monthlyIncomeMinor");
        return node == null || node.isNull() ? 0L : node.asLong();
    }
}
