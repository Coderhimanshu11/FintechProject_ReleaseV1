package com.fintech.platform.payment;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.utility.DockerImageName;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * Full-stack saga verification: real Postgres/Redis/Kafka via Testcontainers, the
 * ledger stubbed with WireMock so every failure mode is scriptable — the exact
 * scenarios from design §8: happy pivot, replay, definitive rejection, outage parking,
 * crash-equivalent recovery, event publication, circuit-open fast parking.
 */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "payment.recovery.poll-interval-ms=500",
        // Must exceed the duration of an in-flight request, or recovery re-drives a
        // payment that is still being processed — harmless in production (the ledger
        // idempotency key turns it into a replay) but wasteful, which is exactly why
        // the production default is 30s.
        "payment.recovery.stuck-after-ms=8000",
        "platform.outbox.poll-interval-ms=200",
        "payment.limits.max-per-payment-minor=100000",
        "payment.limits.daily-cap-minor=10000000",
        // Generous on purpose: this suite tests saga logic, and timeout behaviour is
        // covered deterministically by the stubbed-503 cases below. A tight timeout
        // here would only measure how loaded the build machine is.
        "payment.ledger.connect-timeout-ms=5000",
        "payment.ledger.read-timeout-ms=10000",
        "resilience4j.retry.instances.ledger.max-attempts=2",
        "resilience4j.retry.instances.ledger.wait-duration=50ms",
        "resilience4j.circuitbreaker.instances.ledger.sliding-window-size=4",
        "resilience4j.circuitbreaker.instances.ledger.minimum-number-of-calls=4",
        "resilience4j.circuitbreaker.instances.ledger.wait-duration-in-open-state=30s",
        "management.tracing.sampling.probability=0.0",
        "logging.structured.format.console="
})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class PaymentServiceIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

    @Container
    @ServiceConnection
    static KafkaContainer kafka =
            new KafkaContainer(DockerImageName.parse("apache/kafka-native:3.8.0"));

    @Container
    @ServiceConnection
    static GenericContainer<?> redis =
            new GenericContainer<>("redis:7-alpine").withExposedPorts(6379);

    static WireMockServer ledgerMock =
            new WireMockServer(WireMockConfiguration.wireMockConfig().dynamicPort());

    static {
        ledgerMock.start();
    }

    @DynamicPropertySource
    static void ledgerUrl(DynamicPropertyRegistry registry) {
        registry.add("payment.ledger.base-url", ledgerMock::baseUrl);
    }

    @Autowired
    private TestRestTemplate rest;
    @Autowired
    private ObjectMapper objectMapper;

    private final UUID sourceAccount = UUID.randomUUID();
    private final UUID destinationAccount = UUID.randomUUID();
    private static String happyPaymentId;

    @AfterAll
    void tearDown() {
        ledgerMock.stop();
    }

    // --- helpers ---

    private void stubLedgerSuccess() {
        ledgerMock.resetAll();
        ledgerMock.stubFor(post(urlEqualTo("/v1/entries")).willReturn(aResponse()
                .withStatus(201)
                .withHeader("Content-Type", "application/json")
                .withBody("{\"entryId\":\"" + UUID.randomUUID() + "\",\"entryRef\":\"x\",\"replay\":false}")));
    }

    private void stubLedgerRejection(String code) {
        ledgerMock.resetAll();
        ledgerMock.stubFor(post(urlEqualTo("/v1/entries")).willReturn(aResponse()
                .withStatus(422)
                .withHeader("Content-Type", "application/problem+json")
                .withBody("{\"title\":\"" + code + "\",\"code\":\"" + code + "\"}")));
    }

    private void stubLedgerOutage() {
        ledgerMock.resetAll();
        ledgerMock.stubFor(post(urlEqualTo("/v1/entries"))
                .willReturn(aResponse().withStatus(503)));
    }

    private ResponseEntity<JsonNode> initiate(String idempotencyKey, long amountMinor) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("Idempotency-Key", idempotencyKey);
        headers.set("X-Requested-By", "it-user");
        Map<String, Object> body = new HashMap<>();
        body.put("type", "TRANSFER");
        body.put("sourceAccountId", sourceAccount.toString());
        body.put("destinationAccountId", destinationAccount.toString());
        body.put("amountMinor", amountMinor);
        body.put("currency", "USD");
        body.put("description", "it transfer");
        return rest.postForEntity("/v1/payments", new HttpEntity<>(body, headers), JsonNode.class);
    }

    private String statusOf(String paymentId) {
        return rest.getForEntity("/v1/payments/" + paymentId, JsonNode.class)
                .getBody().get("status").asText();
    }

    // --- scenarios ---

    @Test
    @Order(1)
    void happyTransferCompletesSynchronously() {
        stubLedgerSuccess();

        ResponseEntity<JsonNode> response = initiate("it-key-1", 500_00);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(response.getBody().get("status").asText()).isEqualTo("COMPLETED");
        assertThat(response.getBody().get("ledgerEntryId").asText()).isNotBlank();
        happyPaymentId = response.getBody().get("id").asText();

        ledgerMock.verify(1, postRequestedFor(urlEqualTo("/v1/entries")));
    }

    @Test
    @Order(2)
    void sameIdempotencyKeyReplaysWithoutSecondLedgerCall() {
        ResponseEntity<JsonNode> replay = initiate("it-key-1", 500_00);

        assertThat(replay.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(replay.getBody().get("id").asText()).isEqualTo(happyPaymentId);
        ledgerMock.verify(1, postRequestedFor(urlEqualTo("/v1/entries")));
    }

    @Test
    @Order(3)
    void ledgerRejectionFailsTerminallyWithProblemDetail() {
        stubLedgerRejection("INSUFFICIENT_FUNDS");

        ResponseEntity<JsonNode> response = initiate("it-key-3", 500_00);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(response.getBody().get("code").asText()).isEqualTo("INSUFFICIENT_FUNDS");
        String paymentId = response.getBody().get("paymentId").asText();
        assertThat(statusOf(paymentId)).isEqualTo("FAILED");
    }

    @Test
    @Order(4)
    void perPaymentLimitFailsBeforeTheLedger() {
        stubLedgerSuccess();

        ResponseEntity<JsonNode> response = initiate("it-key-4", 999_999_00);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(response.getBody().get("code").asText()).isEqualTo("LIMIT_EXCEEDED");
        ledgerMock.verify(0, postRequestedFor(urlEqualTo("/v1/entries")));
    }

    @Test
    @Order(5)
    void ledgerOutageParksThenRecoveryCompletes() {
        stubLedgerOutage();

        ResponseEntity<JsonNode> parked = initiate("it-key-5", 300_00);
        assertThat(parked.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
        assertThat(parked.getBody().get("status").asText()).isEqualTo("LEDGER_PENDING");
        String paymentId = parked.getBody().get("id").asText();

        stubLedgerSuccess(); // the outage "heals"

        await().atMost(Duration.ofSeconds(45)).untilAsserted(() ->
                assertThat(statusOf(paymentId)).isEqualTo("COMPLETED"));
    }

    @Test
    @Order(6)
    void completedEventsReachKafkaWithPaymentIdAsKey() throws Exception {
        Properties props = new Properties();
        props.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, kafka.getBootstrapServers());
        props.put(ConsumerConfig.GROUP_ID_CONFIG, "it-" + UUID.randomUUID());
        props.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        props.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        props.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        try (KafkaConsumer<String, String> consumer = new KafkaConsumer<>(props)) {
            consumer.subscribe(List.of("fintech.payments.v1"));
            List<ConsumerRecord<String, String>> consumed = new ArrayList<>();
            await().atMost(Duration.ofSeconds(30)).untilAsserted(() -> {
                consumer.poll(Duration.ofMillis(500)).forEach(consumed::add);
                assertThat(consumed).isNotEmpty();
            });
            boolean sawCompletedForHappyPayment = false;
            for (ConsumerRecord<String, String> record : consumed) {
                JsonNode envelope = objectMapper.readTree(record.value());
                assertThat(record.key()).isEqualTo(envelope.get("aggregateId").asText());
                if (envelope.get("type").asText().equals("payment.completed")
                        && record.key().equals(happyPaymentId)) {
                    sawCompletedForHappyPayment = true;
                    assertThat(envelope.get("payload").get("ledgerEntryId").asText()).isNotBlank();
                }
            }
            assertThat(sawCompletedForHappyPayment).isTrue();
        }
    }

    @Test
    @Order(7)
    void sustainedOutageOpensCircuitAndKeepsParkingFast() {
        stubLedgerOutage();

        // Enough failing calls to trip the breaker (window 4, threshold 50%)...
        for (int i = 0; i < 4; i++) {
            ResponseEntity<JsonNode> parked = initiate("it-key-cb-" + i, 100_00);
            assertThat(parked.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
        }
        // ...after which parking must keep working via the CallNotPermitted path.
        ResponseEntity<JsonNode> afterOpen = initiate("it-key-cb-final", 100_00);
        assertThat(afterOpen.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
        assertThat(afterOpen.getBody().get("status").asText()).isEqualTo("LEDGER_PENDING");
    }
}
