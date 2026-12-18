package com.fintech.platform.credit;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.utility.DockerImageName;

import java.time.Duration;
import java.util.Map;
import java.util.UUID;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * Full-stack verification against real Postgres, Redis and Kafka, with the ledger stubbed
 * by WireMock so every failure mode from design §8 is scriptable rather than hoped for.
 *
 * <p>The cases that matter are the unhappy ones: an unknown ledger outcome must park (not
 * fail, not double-post), the recovery job must drain it, and a replayed application must
 * return the original decision rather than underwriting twice.
 */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "credit.batch.recovery-after-seconds=1",
        "credit.batch.recovery-interval-ms=500",
        "credit.batch.drift-initial-delay-ms=1000",
        "credit.batch.drift-interval-ms=2000",
        "platform.outbox.poll-interval-ms=200",
        // Generous: this suite measures saga logic, not build-machine load. Timeout
        // behaviour is exercised deterministically by the stubbed 503 below.
        "credit.ledger.connect-timeout-ms=5000",
        "credit.ledger.read-timeout-ms=10000",
        "resilience4j.retry.instances.ledger.max-attempts=2",
        "resilience4j.retry.instances.ledger.wait-duration=50ms",
        "resilience4j.circuitbreaker.instances.ledger.sliding-window-size=20",
        "resilience4j.circuitbreaker.instances.ledger.minimum-number-of-calls=20",
        // Cron jobs must not fire on their own schedule mid-test; they are driven
        // explicitly below. 29 February at 03:00 will not occur during this run.
        "credit.batch.accrual-cron=0 0 3 29 2 *",
        "credit.batch.sweep-cron=0 0 3 29 2 *",
        "management.tracing.sampling.probability=0.0",
        "logging.structured.format.console="
})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class CreditServiceIntegrationTest {

    @ServiceConnection
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    @ServiceConnection
    static final KafkaContainer KAFKA =
            new KafkaContainer(DockerImageName.parse("apache/kafka-native:3.8.0"));

    @SuppressWarnings("resource")
    static final GenericContainer<?> REDIS =
            new GenericContainer<>(DockerImageName.parse("redis:7-alpine")).withExposedPorts(6379);

    /**
     * WireMock starts in a static initializer, not {@code @BeforeAll}: Spring evaluates
     * {@code @DynamicPropertySource} while building the context, which happens first.
     */
    static final WireMockServer LEDGER =
            new WireMockServer(WireMockConfiguration.options().dynamicPort());

    static {
        POSTGRES.start();
        KAFKA.start();
        REDIS.start();
        LEDGER.start();
    }

    private static final UUID CUSTOMER_ID = UUID.randomUUID();
    private static final UUID DISBURSEMENT_ACCOUNT = UUID.randomUUID();

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("credit.ledger.base-url", LEDGER::baseUrl);
        registry.add("spring.data.redis.host", REDIS::getHost);
        registry.add("spring.data.redis.port", () -> REDIS.getMappedPort(6379));
    }

    @AfterAll
    static void stopWireMock() {
        LEDGER.stop();
    }

    @Autowired
    private TestRestTemplate rest;

    @Autowired
    private JdbcTemplate jdbc;

    @BeforeEach
    void resetStubsAndVerifyCustomer() {
        LEDGER.resetAll();
        // The KYC projection would normally arrive over Kafka; seeding it directly keeps
        // this suite focused on the lending logic rather than on customer-service.
        jdbc.update("""
                insert into customer_profiles (customer_id, kyc_verified, monthly_income_minor,
                                               updated_at)
                values (?, true, 5000000, now())
                on conflict (customer_id) do update set kyc_verified = true
                """, CUSTOMER_ID);
    }

    // --- helpers ----------------------------------------------------------------------

    private void stubLedgerAccepts() {
        LEDGER.stubFor(post(urlEqualTo("/v1/entries")).willReturn(aResponse()
                .withStatus(200)
                .withHeader("Content-Type", "application/json")
                .withBody("""
                        {"entryId":"%s","entryRef":"ref","replay":false}
                        """.formatted(UUID.randomUUID()))));
    }

    private void stubLedgerUnavailable() {
        LEDGER.stubFor(post(urlEqualTo("/v1/entries")).willReturn(aResponse().withStatus(503)));
    }

    private void stubLedgerRejects() {
        LEDGER.stubFor(post(urlEqualTo("/v1/entries")).willReturn(aResponse()
                .withStatus(422)
                .withHeader("Content-Type", "application/problem+json")
                .withBody("{\"code\":\"ACCOUNT_FROZEN\"}")));
    }

    private ResponseEntity<Map> applyForLoan(String idempotencyKey, long principalMinor,
                                             int termMonths) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("Idempotency-Key", idempotencyKey);
        return rest.postForEntity("/v1/loan-applications", new HttpEntity<>(Map.of(
                "customerId", CUSTOMER_ID.toString(),
                "principalMinor", principalMinor,
                "currency", "USD",
                "termMonths", termMonths), headers), Map.class);
    }

    private ResponseEntity<Map> disburse(String applicationId) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        return rest.postForEntity("/v1/loan-applications/" + applicationId + "/disburse",
                new HttpEntity<>(Map.of("disbursementAccountId", DISBURSEMENT_ACCOUNT.toString()),
                        headers), Map.class);
    }

    // --- tests ------------------------------------------------------------------------

    @Test
    @Order(1)
    @SuppressWarnings("unchecked")
    void approvesAndDisbursesAViableApplication() {
        stubLedgerAccepts();

        ResponseEntity<Map> applied = applyForLoan(UUID.randomUUID().toString(), 10_000_000L, 12);
        assertThat(applied.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(applied.getBody().get("status")).isEqualTo("APPROVED");

        ResponseEntity<Map> loan = disburse((String) applied.getBody().get("id"));
        assertThat(loan.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(loan.getBody().get("status")).isEqualTo("ACTIVE");
        assertThat(loan.getBody().get("ledgerEntryId")).isNotNull();
    }

    @Test
    @Order(2)
    @SuppressWarnings("unchecked")
    void scheduleSumsExactlyToThePrincipal() {
        stubLedgerAccepts();
        ResponseEntity<Map> applied = applyForLoan(UUID.randomUUID().toString(), 999_999L, 37);
        ResponseEntity<Map> loan = disburse((String) applied.getBody().get("id"));

        ResponseEntity<Map> schedule = rest.getForEntity(
                "/v1/loans/" + loan.getBody().get("id") + "/schedule", Map.class);

        assertThat(schedule.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(((Number) schedule.getBody().get("totalPrincipalMinor")).longValue())
                .isEqualTo(999_999L);
        assertThat((java.util.List<?>) schedule.getBody().get("installments")).hasSize(37);
    }

    @Test
    @Order(3)
    @SuppressWarnings("unchecked")
    void replayingAnApplicationReturnsTheOriginalDecision() {
        String key = UUID.randomUUID().toString();

        ResponseEntity<Map> first = applyForLoan(key, 5_000_000L, 24);
        ResponseEntity<Map> replay = applyForLoan(key, 5_000_000L, 24);

        assertThat(first.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        // 200, not 201: a replay created nothing, and the client is entitled to know.
        assertThat(replay.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(replay.getBody().get("id")).isEqualTo(first.getBody().get("id"));
    }

    @Test
    @Order(4)
    @SuppressWarnings("unchecked")
    void parksWhenTheLedgerOutcomeIsUnknownThenRecovers() {
        stubLedgerUnavailable();
        ResponseEntity<Map> applied = applyForLoan(UUID.randomUUID().toString(), 2_000_000L, 12);
        String applicationId = (String) applied.getBody().get("id");

        ResponseEntity<Map> parked = disburse(applicationId);
        // Parked, not failed: nobody knows whether the money moved, and guessing either
        // way is how a customer gets paid twice or never.
        assertThat(parked.getBody().get("status")).isEqualTo("DISBURSEMENT_PENDING");
        String loanId = (String) parked.getBody().get("id");

        // The ledger comes back. The recovery job re-drives with the same entryRef.
        stubLedgerAccepts();
        await().atMost(Duration.ofSeconds(30)).pollInterval(Duration.ofMillis(500))
                .untilAsserted(() -> {
                    ResponseEntity<Map> loan = rest.getForEntity("/v1/loans/" + loanId, Map.class);
                    assertThat(loan.getBody().get("status")).isEqualTo("ACTIVE");
                });
    }

    @Test
    @Order(5)
    @SuppressWarnings("unchecked")
    void failsWhenTheLedgerDefinitivelyRejects() {
        stubLedgerRejects();
        ResponseEntity<Map> applied = applyForLoan(UUID.randomUUID().toString(), 3_000_000L, 12);

        ResponseEntity<Map> loan = disburse((String) applied.getBody().get("id"));

        // A 4xx is an answer. Parking here would re-drive a decision forever.
        assertThat(loan.getBody().get("status")).isEqualTo("DISBURSEMENT_FAILED");
    }

    @Test
    @Order(6)
    @SuppressWarnings("unchecked")
    void rejectsAnApplicantWhoseIdentityIsNotVerified() {
        UUID unverified = UUID.randomUUID();
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("Idempotency-Key", UUID.randomUUID().toString());

        ResponseEntity<Map> applied = rest.postForEntity("/v1/loan-applications",
                new HttpEntity<>(Map.of(
                        "customerId", unverified.toString(),
                        "principalMinor", 1_000_000L,
                        "currency", "USD",
                        "termMonths", 12), headers), Map.class);

        assertThat(applied.getBody().get("status")).isEqualTo("REJECTED");
        // The unknown customer defaults to "not verified" — a delay, never an unsecured loan.
        assertThat(applied.getBody().get("decisionReasonCode")).isEqualTo("KYC_NOT_VERIFIED");
    }

    @Test
    @Order(7)
    @SuppressWarnings("unchecked")
    void repaymentReducesOutstandingPrincipal() {
        stubLedgerAccepts();
        ResponseEntity<Map> applied = applyForLoan(UUID.randomUUID().toString(), 1_200_000L, 12);
        ResponseEntity<Map> loan = disburse((String) applied.getBody().get("id"));
        String loanId = (String) loan.getBody().get("id");
        long emi = ((Number) loan.getBody().get("emiMinor")).longValue();

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("Idempotency-Key", UUID.randomUUID().toString());
        ResponseEntity<Map> repaid = rest.postForEntity("/v1/loans/" + loanId + "/repayments",
                new HttpEntity<>(Map.of(
                        "sourceAccountId", DISBURSEMENT_ACCOUNT.toString(),
                        "amountMinor", emi), headers), Map.class);

        assertThat(repaid.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(((Number) repaid.getBody().get("appliedMinor")).longValue()).isEqualTo(emi);
        assertThat(((Number) repaid.getBody().get("outstandingPrincipalMinor")).longValue())
                .isLessThan(1_200_000L);
    }

    @Test
    @Order(8)
    @SuppressWarnings("unchecked")
    void rejectsOverpaymentRatherThanSilentlyKeepingTheSurplus() {
        stubLedgerAccepts();
        ResponseEntity<Map> applied = applyForLoan(UUID.randomUUID().toString(), 1_200_000L, 12);
        ResponseEntity<Map> loan = disburse((String) applied.getBody().get("id"));
        long emi = ((Number) loan.getBody().get("emiMinor")).longValue();

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("Idempotency-Key", UUID.randomUUID().toString());
        ResponseEntity<Map> response = rest.postForEntity(
                "/v1/loans/" + loan.getBody().get("id") + "/repayments",
                new HttpEntity<>(Map.of(
                        "sourceAccountId", DISBURSEMENT_ACCOUNT.toString(),
                        "amountMinor", emi * 5), headers), Map.class);

        // Early settlement is a real product with its own rules and is not built yet;
        // quietly absorbing the extra money would be the worst of both worlds.
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
    }

    @Test
    @Order(9)
    void accrualIsIdempotentAcrossReruns() {
        UUID lineId = UUID.randomUUID();
        jdbc.update("""
                insert into credit_lines (id, customer_id, limit_minor, drawn_minor,
                                          daily_rate_bp, currency, status, created_at, updated_at)
                values (?, ?, 50000000, 1000000, 5, 'USD', 'ACTIVE', now(), now())
                """, lineId, CUSTOMER_ID);

        var job = new com.fintech.platform.credit.application.service.InterestAccrualJob(
                storePort, java.time.Clock.systemUTC(),
                new io.micrometer.core.instrument.simple.SimpleMeterRegistry());
        var date = java.time.LocalDate.of(2026, 6, 15);

        var first = job.accrueFor(date);
        var second = job.accrueFor(date);

        assertThat(first.linesCharged()).isEqualTo(1);
        // The UNIQUE (line_id, accrual_date) constraint makes the rerun a no-op. This is
        // the property that lets the batch be retried, crash, or run on two pods at once.
        assertThat(second.linesCharged()).isZero();
        Long rows = jdbc.queryForObject(
                "select count(*) from line_accruals where line_id = ? and accrual_date = ?",
                Long.class, lineId, date);
        assertThat(rows).isEqualTo(1L);
    }

    @Autowired
    private com.fintech.platform.credit.application.port.out.CreditStorePort storePort;

    @Test
    @Order(10)
    void portfolioHasNoScheduleDrift() {
        // Every loan created above must still satisfy Σ principal == principal.
        assertThat(storePort.findLoansWithScheduleDrift(100)).isEmpty();
    }
}
