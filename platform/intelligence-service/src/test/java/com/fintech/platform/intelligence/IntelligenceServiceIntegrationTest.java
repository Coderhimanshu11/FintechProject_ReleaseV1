package com.fintech.platform.intelligence;

import com.fasterxml.jackson.databind.JsonNode;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.utility.DockerImageName;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * Verifies the service's central thesis end to end: events arriving asynchronously
 * change what the <em>synchronous</em> rules decide, without the payment path ever
 * waiting for that work.
 */
@EnabledIf("com.fintech.platform.intelligence.IntelligenceServiceIntegrationTest#dockerAvailable")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "intelligence.rules.velocity-count-per-hour=3",
        "intelligence.rules.large-amount-minor=200000",
        "management.tracing.sampling.probability=0.0",
        "logging.structured.format.console="
})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class IntelligenceServiceIntegrationTest {

    @ServiceConnection
    static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>("postgres:16-alpine");

    @ServiceConnection
    static final KafkaContainer KAFKA =
            new KafkaContainer(DockerImageName.parse("apache/kafka-native:3.8.0"));

    static {
        if (dockerAvailable()) {
            POSTGRES.start();
            KAFKA.start();
        }
    }

    static boolean dockerAvailable() {
        try {
            return DockerClientFactory.instance().isDockerAvailable();
        } catch (RuntimeException e) {
            return false;
        }
    }

    @Autowired
    private TestRestTemplate rest;

    private static final UUID ACCOUNT = UUID.randomUUID();
    private static final UUID PAYEE = UUID.randomUUID();

    // --- helpers ---

    private ResponseEntity<JsonNode> assess(UUID paymentId, UUID account, UUID counterparty,
                                            long amountMinor) {
        return rest.postForEntity("/v1/risk/assess", Map.of(
                "paymentId", paymentId.toString(),
                "accountId", account.toString(),
                "counterpartyAccountId", counterparty.toString(),
                "amountMinor", amountMinor,
                "currency", "USD"), JsonNode.class);
    }

    /** Publishes a payment.completed envelope exactly as payment-service's outbox would. */
    private void publishPaymentCompleted(UUID eventId, UUID paymentId, UUID source,
                                         UUID destination, long amountMinor) {
        Properties props = new Properties();
        props.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers());
        props.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        props.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        String envelope = """
                {"eventId":"%s","aggregateId":"%s","type":"payment.completed","version":1,
                 "occurredAt":"%s","traceparent":null,
                 "payload":{"paymentId":"%s","type":"TRANSFER","sourceAccountId":"%s",
                 "destinationAccountId":"%s","amountMinor":%d,"currency":"USD",
                 "ledgerEntryId":"%s","occurredAt":"%s"}}
                """.formatted(eventId, paymentId, Instant.now(), paymentId, source,
                destination, amountMinor, UUID.randomUUID(), Instant.now());
        try (KafkaProducer<String, String> producer = new KafkaProducer<>(props)) {
            producer.send(new ProducerRecord<>("fintech.payments.v1", paymentId.toString(),
                    envelope));
            producer.flush();
        }
    }

    private long lifetimePayments(UUID account) {
        return rest.getForEntity("/v1/insights/accounts/" + account, JsonNode.class)
                .getBody().get("lifetimePayments").asLong();
    }

    // --- scenarios ---

    @Test
    @Order(1)
    void newAccountIsFlaggedButNotBlockedForAnOrdinaryPayment() {
        ResponseEntity<JsonNode> response = assess(UUID.randomUUID(), ACCOUNT, PAYEE, 5_000L);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        // No history and an unseen payee are signals, but not enough to reject.
        assertThat(response.getBody().get("decision").asText()).isIn("APPROVE", "REVIEW");
        assertThat(response.getBody().get("triggeredRules").toString())
                .contains("NEW_ACCOUNT").contains("FIRST_TIME_COUNTERPARTY");
    }

    @Test
    @Order(2)
    void newAccountAttemptingALargePaymentToAnUnknownPayeeIsRejected() {
        ResponseEntity<JsonNode> response = assess(UUID.randomUUID(), UUID.randomUUID(),
                UUID.randomUUID(), 900_000L);

        assertThat(response.getBody().get("decision").asText()).isEqualTo("REJECT");
        // The audit answer to "why was this blocked?" is human-readable, not a bare score.
        assertThat(response.getBody().get("reason").asText())
                .contains("no prior payment history");
    }

    @Test
    @Order(3)
    void assessmentReplayReturnsTheStoredDecision() {
        UUID paymentId = UUID.randomUUID();
        JsonNode first = assess(paymentId, ACCOUNT, PAYEE, 5_000L).getBody();
        JsonNode replay = assess(paymentId, ACCOUNT, PAYEE, 999_999L).getBody();

        // Same payment id: the original decision stands, even with different inputs.
        assertThat(replay.get("decision").asText()).isEqualTo(first.get("decision").asText());
        assertThat(replay.get("score").asInt()).isEqualTo(first.get("score").asInt());
    }

    @Test
    @Order(4)
    void consumedEventsChangeWhatTheSynchronousRulesDecide() {
        publishPaymentCompleted(UUID.randomUUID(), UUID.randomUUID(), ACCOUNT, PAYEE, 10_000L);

        await().atMost(Duration.ofSeconds(30))
                .untilAsserted(() -> assertThat(lifetimePayments(ACCOUNT)).isEqualTo(1));

        // The account now has history and a known payee: both signals disappear.
        JsonNode assessment = assess(UUID.randomUUID(), ACCOUNT, PAYEE, 5_000L).getBody();
        assertThat(assessment.get("triggeredRules").toString())
                .doesNotContain("NEW_ACCOUNT")
                .doesNotContain("FIRST_TIME_COUNTERPARTY");
        assertThat(assessment.get("decision").asText()).isEqualTo("APPROVE");
    }

    @Test
    @Order(5)
    void duplicateDeliveryIsCountedOnce() {
        UUID eventId = UUID.randomUUID();
        UUID paymentId = UUID.randomUUID();
        long before = lifetimePayments(ACCOUNT);

        publishPaymentCompleted(eventId, paymentId, ACCOUNT, PAYEE, 1_000L);
        await().atMost(Duration.ofSeconds(30))
                .untilAsserted(() -> assertThat(lifetimePayments(ACCOUNT)).isEqualTo(before + 1));

        // Same eventId redelivered — without the idempotency claim this would inflate
        // velocity counters and eventually reject legitimate payments.
        publishPaymentCompleted(eventId, paymentId, ACCOUNT, PAYEE, 1_000L);
        publishPaymentCompleted(eventId, paymentId, ACCOUNT, PAYEE, 1_000L);

        await().during(Duration.ofSeconds(3)).atMost(Duration.ofSeconds(10))
                .untilAsserted(() -> assertThat(lifetimePayments(ACCOUNT)).isEqualTo(before + 1));
    }

    @Test
    @Order(6)
    void velocityBuiltFromEventsEventuallyTriggersRejection() {
        UUID burstAccount = UUID.randomUUID();
        UUID payee = UUID.randomUUID();
        for (int i = 0; i < 4; i++) {
            publishPaymentCompleted(UUID.randomUUID(), UUID.randomUUID(), burstAccount, payee,
                    150_000L);
        }
        await().atMost(Duration.ofSeconds(30))
                .untilAsserted(() -> assertThat(lifetimePayments(burstAccount)).isEqualTo(4));

        // 4 payments in the hour exceeds the configured threshold of 3, and the hourly
        // amount ceiling is breached too: the combination rejects.
        JsonNode assessment = assess(UUID.randomUUID(), burstAccount, payee, 150_000L).getBody();
        assertThat(assessment.get("decision").asText()).isEqualTo("REJECT");
        assertThat(assessment.get("triggeredRules").toString()).contains("VELOCITY_COUNT");
    }

    @Test
    @Order(7)
    void insightsExposeTheSameReadModelInHumanTerms() {
        JsonNode insights = rest.getForEntity("/v1/insights/accounts/" + ACCOUNT, JsonNode.class)
                .getBody();

        assertThat(insights.get("lifetimePayments").asLong()).isPositive();
        assertThat(insights.get("observations").toString()).contains("payment(s) in the last 24 hours");
    }
}
