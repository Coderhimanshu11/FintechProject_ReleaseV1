package com.fintech.platform.notification;

import com.fintech.platform.notification.application.port.in.NotificationView;
import com.fintech.platform.notification.application.port.out.NotificationStorePort;
import com.fintech.platform.notification.application.service.DeliverySweepJob;
import com.fintech.platform.notification.application.service.NotificationFactory;
import com.fintech.platform.notification.domain.model.NotificationCategory;
import com.fintech.platform.notification.domain.model.NotificationChannel;
import com.fintech.platform.notification.domain.model.NotificationStatus;
import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.utility.DockerImageName;

import java.time.ZoneId;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Full-stack verification with a real Postgres and Kafka, the email provider stubbed by
 * WireMock so every failure mode from design §8 is scriptable.
 *
 * <p>The cases that matter here are the ones a unit test cannot reach: the unique
 * constraint actually preventing a duplicate message, and a provider rejection being
 * treated differently from a provider outage.
 */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(properties = {
        // The sweep is driven explicitly below; a background timer would race the assertions.
        "notification.sweep.interval-ms=3600000",
        "platform.outbox.poll-interval-ms=200",
        "notification.email.read-timeout-ms=5000",
        "resilience4j.circuitbreaker.instances.emailProvider.sliding-window-size=50",
        "resilience4j.circuitbreaker.instances.emailProvider.minimum-number-of-calls=50",
        "management.tracing.sampling.probability=0.0",
        "logging.structured.format.console="
})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class NotificationServiceIntegrationTest {

    @ServiceConnection
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    @ServiceConnection
    static final KafkaContainer KAFKA =
            new KafkaContainer(DockerImageName.parse("apache/kafka-native:3.8.0"));

    /** Static initializer, not @BeforeAll: @DynamicPropertySource is evaluated first. */
    static final WireMockServer EMAIL =
            new WireMockServer(WireMockConfiguration.options().dynamicPort());

    static {
        POSTGRES.start();
        KAFKA.start();
        EMAIL.start();
    }

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("notification.email.base-url", EMAIL::baseUrl);
    }

    @AfterAll
    static void stopWireMock() {
        EMAIL.stop();
    }

    @Autowired
    private NotificationFactory factory;
    @Autowired
    private NotificationStorePort store;
    @Autowired
    private DeliverySweepJob sweep;

    @BeforeEach
    void resetStubs() {
        EMAIL.resetAll();
    }

    private void stubProviderAccepts() {
        EMAIL.stubFor(post(urlEqualTo("/v1/messages")).willReturn(aResponse()
                .withStatus(200)
                .withHeader("Content-Type", "application/json")
                .withBody("{\"messageId\":\"provider-123\"}")));
    }

    private Map<String, String> paymentValues() {
        return Map.of("amount", "25000", "currency", "USD");
    }

    @Test
    void createsAndDeliversANotification() {
        stubProviderAccepts();
        UUID eventId = UUID.randomUUID();
        UUID recipient = UUID.randomUUID();

        Optional<NotificationView> created = factory.createFor(eventId, recipient,
                NotificationChannel.EMAIL, "payment.completed", paymentValues());

        assertThat(created).isPresent();
        assertThat(created.get().status()).isEqualTo(NotificationStatus.PENDING);
        assertThat(created.get().renderedSubject()).isEqualTo("Payment of 25000 completed");

        sweep.runSweep();

        NotificationView after = store.findById(created.get().id()).orElseThrow();
        assertThat(after.status()).isEqualTo(NotificationStatus.SENT);
        // The body must not outlive a successful delivery.
        assertThat(store.findPendingBody(after.id())).isEmpty();
    }

    @Test
    void aRedeliveredEventProducesExactlyOneMessage() {
        stubProviderAccepts();
        UUID eventId = UUID.randomUUID();
        UUID recipient = UUID.randomUUID();

        Optional<NotificationView> first = factory.createFor(eventId, recipient,
                NotificationChannel.EMAIL, "payment.completed", paymentValues());
        Optional<NotificationView> duplicate = factory.createFor(eventId, recipient,
                NotificationChannel.EMAIL, "payment.completed", paymentValues());

        assertThat(first).isPresent();
        // The unique constraint refused the second. This is the property that stops a
        // customer receiving the same "you were debited" message twice.
        assertThat(duplicate).isEmpty();
    }

    @Test
    void aProviderOutageIsRetriedRatherThanAbandoned() {
        EMAIL.stubFor(post(urlEqualTo("/v1/messages")).willReturn(aResponse().withStatus(503)));
        UUID eventId = UUID.randomUUID();

        NotificationView created = factory.createFor(eventId, UUID.randomUUID(),
                NotificationChannel.EMAIL, "payment.completed", paymentValues()).orElseThrow();

        sweep.runSweep();

        NotificationView after = store.findById(created.id()).orElseThrow();
        assertThat(after.status()).isEqualTo(NotificationStatus.FAILED);
        // Scheduled for another attempt, and the body kept so there is something to resend.
        assertThat(after.nextAttemptAt()).isNotNull();
        assertThat(store.findPendingBody(after.id())).isPresent();
    }

    @Test
    void aProviderRejectionIsNeverRetried() {
        EMAIL.stubFor(post(urlEqualTo("/v1/messages")).willReturn(aResponse().withStatus(422)));
        UUID eventId = UUID.randomUUID();

        NotificationView created = factory.createFor(eventId, UUID.randomUUID(),
                NotificationChannel.EMAIL, "payment.completed", paymentValues()).orElseThrow();

        sweep.runSweep();

        NotificationView after = store.findById(created.id()).orElseThrow();
        assertThat(after.status()).isEqualTo(NotificationStatus.FAILED);
        // An invalid address will be exactly as invalid in six hours.
        assertThat(after.nextAttemptAt()).isNull();
        assertThat(after.failureReason()).contains("REJECTED");
    }

    @Test
    void anOperatorCanRedriveAPermanentlyFailedNotification() {
        EMAIL.stubFor(post(urlEqualTo("/v1/messages")).willReturn(aResponse().withStatus(422)));
        NotificationView created = factory.createFor(UUID.randomUUID(), UUID.randomUUID(),
                NotificationChannel.EMAIL, "payment.completed", paymentValues()).orElseThrow();
        sweep.runSweep();

        assertThat(store.redrive(created.id(), java.time.Instant.now())).isTrue();

        stubProviderAccepts();
        sweep.runSweep();
        assertThat(store.findById(created.id()).orElseThrow().status())
                .isEqualTo(NotificationStatus.SENT);
    }

    @Test
    void anOptedOutMarketingMessageIsRecordedAsSuppressed() {
        UUID recipient = UUID.randomUUID();
        store.upsertPreference(new NotificationStorePort.RecipientPreference(recipient,
                NotificationChannel.EMAIL, NotificationCategory.TRANSACTIONAL, false,
                null, null, ZoneId.of("UTC")));

        NotificationView created = factory.createFor(UUID.randomUUID(), recipient,
                NotificationChannel.EMAIL, "payment.completed", paymentValues()).orElseThrow();

        // Suppressed, and recorded — "we deliberately did not tell them" is an auditable
        // decision, not an absent row.
        assertThat(created.status()).isEqualTo(NotificationStatus.SUPPRESSED);
        assertThat(store.findPendingBody(created.id())).isEmpty();
    }

    @Test
    void theDatabaseItselfRefusesToStoreASecurityOptOut() {
        // Defence in depth: the API rejects this, and so does a CHECK constraint. A
        // mandatory notice must survive a bad migration or a direct UPDATE, not merely a
        // well-behaved caller.
        UUID recipient = UUID.randomUUID();

        assertThatThrownBy(() -> store.upsertPreference(
                new NotificationStorePort.RecipientPreference(recipient,
                        NotificationChannel.EMAIL, NotificationCategory.SECURITY, false,
                        null, null, ZoneId.of("UTC"))))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void aSecurityNoticeIgnoresAnAllDayQuietWindow() {
        stubProviderAccepts();
        UUID recipient = UUID.randomUUID();
        // enabled=true is the only value the constraint permits for SECURITY; the quiet
        // window is the part that must be ignored.
        store.upsertPreference(new NotificationStorePort.RecipientPreference(recipient,
                NotificationChannel.EMAIL, NotificationCategory.SECURITY, true,
                0, 23, ZoneId.of("UTC")));

        NotificationView created = factory.createFor(UUID.randomUUID(), recipient,
                NotificationChannel.EMAIL, "identity.token.reuse", Map.of()).orElseThrow();

        // For a fraud alert the quiet-hours delay is the attack window.
        assertThat(created.status()).isEqualTo(NotificationStatus.PENDING);
        sweep.runSweep();
        assertThat(store.findById(created.id()).orElseThrow().status())
                .isEqualTo(NotificationStatus.SENT);
    }

    @Test
    void aMissingTemplateProducesNoNotificationRatherThanAnError() {
        assertThat(factory.createFor(UUID.randomUUID(), UUID.randomUUID(),
                NotificationChannel.SMS, "payment.completed", paymentValues())).isEmpty();
    }

    @Test
    void aTemplateWithAMissingValueFailsThatMessageOnly() {
        // 'reason' is required by the payment.failed template and deliberately absent.
        assertThat(factory.createFor(UUID.randomUUID(), UUID.randomUUID(),
                NotificationChannel.EMAIL, "payment.failed",
                Map.of("amount", "100", "currency", "USD"))).isEmpty();

        // The next, well-formed notification still works — the batch was not poisoned.
        stubProviderAccepts();
        assertThat(factory.createFor(UUID.randomUUID(), UUID.randomUUID(),
                NotificationChannel.EMAIL, "payment.completed", paymentValues())).isPresent();
    }
}
