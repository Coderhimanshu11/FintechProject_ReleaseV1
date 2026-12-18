package com.fintech.platform.ledger;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * Full-stack verification against real Postgres and Kafka: posting engine, idempotent
 * replay (fast path and concurrent race), overdraft/unbalanced rejection, statement
 * projections, reconciliation invariants, and outbox → Kafka delivery.
 */
@EnabledIfDockerAvailable
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "ledger.outbox.poll-interval-ms=200",
        "management.tracing.sampling.probability=0.0",
        "logging.structured.format.console="
})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class LedgerServiceIntegrationTest extends PlatformContainers {

    @Autowired
    private TestRestTemplate rest;
    @Autowired
    private ObjectMapper objectMapper;

    private String suspenseId;
    private String aliceId;
    private String bobId;
    private KafkaConsumer<String, String> consumer;
    private final List<ConsumerRecord<String, String>> consumed = new ArrayList<>();

    @BeforeAll
    void setUp() {
        suspenseId = createAccount("system", "SUSPENSE", true);
        aliceId = createAccount("cust-alice", "LIABILITY", false);
        bobId = createAccount("cust-bob", "LIABILITY", false);

        Properties props = new Properties();
        props.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers());
        props.put(ConsumerConfig.GROUP_ID_CONFIG, "it-" + UUID.randomUUID());
        props.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        props.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        props.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        consumer = new KafkaConsumer<>(props);
        consumer.subscribe(List.of("fintech.ledger.entries.v1"));
    }

    @AfterAll
    void tearDown() {
        if (consumer != null) {
            consumer.close();
        }
    }

    private String createAccount(String ownerRef, String type, boolean allowNegative) {
        ResponseEntity<JsonNode> response = rest.postForEntity("/v1/accounts",
                Map.of("ownerRef", ownerRef, "type", type, "currency", "USD",
                        "allowNegative", allowNegative), JsonNode.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        return response.getBody().get("id").asText();
    }

    private Map<String, Object> entry(String ref, String idemKey, List<Map<String, Object>> postings) {
        var body = new java.util.HashMap<String, Object>();
        body.put("entryRef", ref);
        if (idemKey != null) {
            body.put("idempotencyKey", idemKey);
        }
        body.put("sourceService", "integration-test");
        body.put("description", "IT entry " + ref);
        body.put("postings", postings);
        return body;
    }

    private static Map<String, Object> leg(String accountId, String direction, long amountMinor) {
        return Map.of("accountId", accountId, "direction", direction,
                "amountMinor", amountMinor, "currency", "USD");
    }

    private long balanceOf(String accountId) {
        JsonNode body = rest.getForEntity("/v1/accounts/" + accountId + "/balance",
                JsonNode.class).getBody();
        return body.get("balanceMinor").asLong();
    }

    @Test
    @Order(1)
    void depositPostsBalancedEntry() {
        ResponseEntity<JsonNode> response = rest.postForEntity("/v1/entries",
                entry("dep-001", "idem-dep-001", List.of(
                        leg(suspenseId, "DEBIT", 100_00),
                        leg(aliceId, "CREDIT", 100_00))), JsonNode.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(response.getBody().get("replay").asBoolean()).isFalse();
        assertThat(balanceOf(aliceId)).isEqualTo(100_00);
        assertThat(balanceOf(suspenseId)).isEqualTo(-100_00);
    }

    @Test
    @Order(2)
    void idempotentReplayReturnsOriginalWithoutDoubleSpend() {
        ResponseEntity<JsonNode> first = rest.postForEntity("/v1/entries",
                entry("tx-001", "idem-tx-001", List.of(
                        leg(aliceId, "DEBIT", 25_00),
                        leg(bobId, "CREDIT", 25_00))), JsonNode.class);
        assertThat(first.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        String entryId = first.getBody().get("entryId").asText();

        ResponseEntity<JsonNode> replay = rest.postForEntity("/v1/entries",
                entry("tx-001", "idem-tx-001", List.of(
                        leg(aliceId, "DEBIT", 25_00),
                        leg(bobId, "CREDIT", 25_00))), JsonNode.class);

        assertThat(replay.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(replay.getBody().get("replay").asBoolean()).isTrue();
        assertThat(replay.getBody().get("entryId").asText()).isEqualTo(entryId);
        assertThat(balanceOf(aliceId)).isEqualTo(75_00);
        assertThat(balanceOf(bobId)).isEqualTo(25_00);
    }

    @Test
    @Order(3)
    void overdraftIsRejectedWithProblemDetail() {
        ResponseEntity<JsonNode> response = rest.postForEntity("/v1/entries",
                entry("tx-overdraft", null, List.of(
                        leg(aliceId, "DEBIT", 999_999_00),
                        leg(bobId, "CREDIT", 999_999_00))), JsonNode.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(response.getBody().get("code").asText()).isEqualTo("INSUFFICIENT_FUNDS");
        assertThat(balanceOf(aliceId)).isEqualTo(75_00);
    }

    @Test
    @Order(4)
    void unbalancedEntryIsRejected() {
        ResponseEntity<JsonNode> response = rest.postForEntity("/v1/entries",
                entry("tx-unbalanced", null, List.of(
                        leg(aliceId, "DEBIT", 10_00),
                        leg(bobId, "CREDIT", 9_99))), JsonNode.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(response.getBody().get("code").asText()).isEqualTo("UNBALANCED_ENTRY");
    }

    @Test
    @Order(5)
    void entryRefReuseWithDifferentKeyConflicts() {
        ResponseEntity<JsonNode> response = rest.postForEntity("/v1/entries",
                entry("tx-001", "idem-different", List.of(
                        leg(aliceId, "DEBIT", 1_00),
                        leg(bobId, "CREDIT", 1_00))), JsonNode.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(response.getBody().get("code").asText()).isEqualTo("DUPLICATE_ENTRY_REF");
    }

    @Test
    @Order(6)
    void statementCarriesRunningBalance() {
        JsonNode body = rest.getForEntity(
                "/v1/accounts/" + aliceId + "/statement?page=0&size=10", JsonNode.class).getBody();
        assertThat(body.get("totalElements").asLong()).isEqualTo(2);
        // Newest first: the 25.00 debit leaving 75.00.
        JsonNode newest = body.get("lines").get(0);
        assertThat(newest.get("direction").asText()).isEqualTo("DEBIT");
        assertThat(newest.get("resultingBalanceMinor").asLong()).isEqualTo(75_00);
    }

    @Test
    @Order(7)
    void reconciliationHoldsAfterAllActivity() {
        JsonNode recon = rest.getForEntity("/v1/recon/daily", JsonNode.class).getBody();
        assertThat(recon.get("journalBalanced").asBoolean()).isTrue();
        assertThat(recon.get("totalDebitsMinor").asLong())
                .isEqualTo(recon.get("totalCreditsMinor").asLong());
        assertThat(recon.get("drift")).isEmpty();
    }

    @Test
    @Order(8)
    void outboxDeliversEnvelopedEventsToKafka() throws Exception {
        // Deposit (2 legs) + transfer (2 legs) = at least 4 events.
        await().atMost(Duration.ofSeconds(30)).untilAsserted(() -> {
            consumer.poll(Duration.ofMillis(500)).forEach(consumed::add);
            assertThat(consumed).hasSizeGreaterThanOrEqualTo(4);
        });

        ConsumerRecord<String, String> record = consumed.get(0);
        JsonNode envelope = objectMapper.readTree(record.value());
        assertThat(envelope.get("eventId").asText()).isNotBlank();
        assertThat(envelope.get("type").asText()).isEqualTo("ledger.posting.recorded");
        assertThat(envelope.get("version").asInt()).isEqualTo(1);
        // Partition key = aggregate (account) id — the per-account ordering contract.
        assertThat(record.key()).isEqualTo(envelope.get("aggregateId").asText());
        assertThat(envelope.get("payload").get("resultingBalanceMinor")).isNotNull();
    }

    @Test
    @Order(9)
    void concurrentRequestsWithSameIdempotencyKeyPostExactlyOnce() throws Exception {
        long aliceBefore = balanceOf(aliceId);
        long bobBefore = balanceOf(bobId);
        Map<String, Object> body = entry("tx-race-001", "idem-race-001", List.of(
                leg(aliceId, "DEBIT", 5_00),
                leg(bobId, "CREDIT", 5_00)));

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<ResponseEntity<JsonNode>>> futures = new ArrayList<>();
        for (int i = 0; i < 2; i++) {
            futures.add(pool.submit(() -> {
                start.await();
                return rest.postForEntity("/v1/entries", body, JsonNode.class);
            }));
        }
        start.countDown();

        List<String> entryIds = new ArrayList<>();
        for (Future<ResponseEntity<JsonNode>> future : futures) {
            ResponseEntity<JsonNode> response = future.get();
            assertThat(response.getStatusCode().is2xxSuccessful()).isTrue();
            entryIds.add(response.getBody().get("entryId").asText());
        }
        pool.shutdown();

        assertThat(entryIds.get(0)).isEqualTo(entryIds.get(1));
        assertThat(balanceOf(aliceId)).isEqualTo(aliceBefore - 5_00);
        assertThat(balanceOf(bobId)).isEqualTo(bobBefore + 5_00);
    }
}
