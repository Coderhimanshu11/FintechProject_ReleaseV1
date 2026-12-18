package com.fintech.platform.customer;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.junit.jupiter.api.AfterAll;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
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
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.MinIOContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.utility.DockerImageName;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * Full KYC lifecycle against real Postgres, Kafka and MinIO. The upload path is
 * exercised end to end: the service issues a pre-signed URL, the test PUTs bytes
 * straight to storage with a plain HTTP client (exactly as a browser would), and the
 * service then verifies the object independently before trusting the confirmation.
 */
@EnabledIf("com.fintech.platform.customer.CustomerServiceIntegrationTest#dockerAvailable")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "platform.outbox.poll-interval-ms=200",
        "management.tracing.sampling.probability=0.0",
        "logging.structured.format.console="
})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class CustomerServiceIntegrationTest {

    @ServiceConnection
    static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>("postgres:16-alpine");

    @ServiceConnection
    static final KafkaContainer KAFKA =
            new KafkaContainer(DockerImageName.parse("apache/kafka-native:3.8.0"));

    static final MinIOContainer MINIO = new MinIOContainer("minio/minio:RELEASE.2024-08-29T01-40-52Z")
            .withUserName("platform")
            .withPassword("platform-secret");

    /** Stands in for identity-service: serves the JWKS this service validates against. */
    static final WireMockServer IDENTITY_MOCK =
            new WireMockServer(WireMockConfiguration.wireMockConfig().dynamicPort());
    static final RSAKey SIGNING_KEY;

    static {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            KeyPair keyPair = generator.generateKeyPair();
            SIGNING_KEY = new RSAKey.Builder((RSAPublicKey) keyPair.getPublic())
                    .privateKey((RSAPrivateKey) keyPair.getPrivate())
                    .keyID(UUID.randomUUID().toString())
                    .build();
        } catch (Exception e) {
            throw new IllegalStateException("Unable to prepare identity stub key", e);
        }
        if (dockerAvailable()) {
            POSTGRES.start();
            KAFKA.start();
            MINIO.start();
        }
        IDENTITY_MOCK.start();
        IDENTITY_MOCK.stubFor(get(urlEqualTo("/.well-known/jwks.json")).willReturn(aResponse()
                .withHeader("Content-Type", "application/json")
                .withBody(new JWKSet(SIGNING_KEY.toPublicJWK()).toString())));
    }

    static boolean dockerAvailable() {
        try {
            return DockerClientFactory.instance().isDockerAvailable();
        } catch (RuntimeException e) {
            return false;
        }
    }

    @AfterAll
    void stopIdentityStub() {
        IDENTITY_MOCK.stop();
    }

    @DynamicPropertySource
    static void dynamicProperties(DynamicPropertyRegistry registry) {
        registry.add("customer.storage.endpoint", MINIO::getS3URL);
        registry.add("customer.storage.access-key", MINIO::getUserName);
        registry.add("customer.storage.secret-key", MINIO::getPassword);
        registry.add("spring.security.oauth2.resourceserver.jwt.jwk-set-uri",
                () -> IDENTITY_MOCK.baseUrl() + "/.well-known/jwks.json");
    }

    /** Mints an identity-service-shaped access token: subject = user id, roles claim. */
    private static String tokenFor(UUID userId, String... roles) {
        try {
            Instant now = Instant.now();
            SignedJWT jwt = new SignedJWT(
                    new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(SIGNING_KEY.getKeyID()).build(),
                    new JWTClaimsSet.Builder()
                            .subject(userId.toString())
                            .issuer(IDENTITY_MOCK.baseUrl())
                            .claim("token_use", "access")
                            .claim("roles", List.of(roles))
                            .issueTime(Date.from(now))
                            .expirationTime(Date.from(now.plus(Duration.ofMinutes(10))))
                            .build());
            jwt.sign(new RSASSASigner(SIGNING_KEY));
            return jwt.serialize();
        } catch (JOSEException e) {
            throw new IllegalStateException(e);
        }
    }

    @Autowired
    private TestRestTemplate rest;
    @Autowired
    private ObjectMapper objectMapper;

    private static final UUID CUSTOMER_USER = UUID.randomUUID();
    private static final UUID OTHER_USER = UUID.randomUUID();
    private static final UUID ADMIN_USER = UUID.randomUUID();
    private static String customerId;
    private static String idProofDocumentId;
    private static String otherUsersDocumentId;

    // --- helpers ---

    /** Calls as a regular customer: bearer token whose subject is the user id. */
    private <T> ResponseEntity<T> as(UUID userId, HttpMethod method, String path,
                                     Object body, Class<T> responseType) {
        return call(tokenFor(userId, "USER"), method, path, body, responseType);
    }

    private <T> ResponseEntity<T> asAdmin(UUID userId, HttpMethod method, String path,
                                          Object body, Class<T> responseType) {
        return call(tokenFor(userId, "USER", "ADMIN"), method, path, body, responseType);
    }

    private <T> ResponseEntity<T> call(String token, HttpMethod method, String path,
                                       Object body, Class<T> responseType) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setBearerAuth(token);
        return rest.exchange(path, method, new HttpEntity<>(body, headers), responseType);
    }

    private Map<String, Object> registrationBody(String name) {
        Map<String, Object> body = new HashMap<>();
        body.put("fullName", name);
        body.put("dateOfBirth", "1990-05-17");
        body.put("phone", "+15551234567");
        body.put("addressLine", "1 Market Street");
        body.put("city", "San Francisco");
        body.put("postalCode", "94105");
        body.put("countryCode", "US");
        return body;
    }

    private String uploadDocument(UUID userId, String type, byte[] content) throws Exception {
        ResponseEntity<JsonNode> ticket = as(userId, HttpMethod.POST, "/v1/customers/me/documents",
                Map.of("type", type, "contentType", "image/png", "sizeBytes", content.length),
                JsonNode.class);
        assertThat(ticket.getStatusCode()).isEqualTo(HttpStatus.CREATED);

        String uploadUrl = ticket.getBody().get("uploadUrl").asText();
        HttpResponse<String> put = HttpClient.newHttpClient().send(
                HttpRequest.newBuilder(URI.create(uploadUrl))
                        .header("Content-Type", "image/png")
                        .PUT(HttpRequest.BodyPublishers.ofByteArray(content))
                        .build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(put.statusCode()).isEqualTo(200);

        return ticket.getBody().get("documentId").asText();
    }

    // --- scenarios ---

    @Test
    @Order(1)
    void registrationIsIdempotentOnTheAuthenticatedUser() {
        ResponseEntity<JsonNode> first = as(CUSTOMER_USER, HttpMethod.POST, "/v1/customers",
                registrationBody("Ada Lovelace"), JsonNode.class);
        assertThat(first.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(first.getBody().get("kycStatus").asText()).isEqualTo("NOT_STARTED");
        customerId = first.getBody().get("id").asText();

        ResponseEntity<JsonNode> retry = as(CUSTOMER_USER, HttpMethod.POST, "/v1/customers",
                registrationBody("Ada Lovelace"), JsonNode.class);
        assertThat(retry.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(retry.getBody().get("id").asText()).isEqualTo(customerId);
    }

    @Test
    @Order(2)
    void submitIsBlockedUntilTheEvidenceSetIsComplete() {
        ResponseEntity<JsonNode> response = as(CUSTOMER_USER, HttpMethod.POST,
                "/v1/customers/me/kyc/submit", null, JsonNode.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(response.getBody().get("code").asText()).isEqualTo("INCOMPLETE_KYC_EVIDENCE");
        List<String> missing = new ArrayList<>();
        response.getBody().get("missingDocuments").forEach(n -> missing.add(n.asText()));
        assertThat(missing).containsExactlyInAnyOrder("ID_PROOF", "ADDRESS_PROOF");
    }

    @Test
    @Order(3)
    void confirmingAnUploadThatDoesNotExistIsRejected() {
        ResponseEntity<JsonNode> ticket = as(CUSTOMER_USER, HttpMethod.POST,
                "/v1/customers/me/documents",
                Map.of("type", "INCOME_PROOF", "contentType", "application/pdf",
                        "sizeBytes", 1024), JsonNode.class);
        String documentId = ticket.getBody().get("documentId").asText();

        // No PUT happened — storage has nothing, so the claim must be refused.
        ResponseEntity<JsonNode> confirm = as(CUSTOMER_USER, HttpMethod.POST,
                "/v1/customers/me/documents/" + documentId + "/confirm", null, JsonNode.class);

        assertThat(confirm.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(confirm.getBody().get("code").asText()).isEqualTo("UPLOAD_NOT_FOUND");
    }

    @Test
    @Order(4)
    void uploadFlowRecordsStorageTruthNotClientClaims() throws Exception {
        byte[] content = "a-real-scanned-document".getBytes(StandardCharsets.UTF_8);
        idProofDocumentId = uploadDocument(CUSTOMER_USER, "ID_PROOF", content);

        ResponseEntity<JsonNode> confirmed = as(CUSTOMER_USER, HttpMethod.POST,
                "/v1/customers/me/documents/" + idProofDocumentId + "/confirm", null,
                JsonNode.class);

        assertThat(confirmed.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(confirmed.getBody().get("status").asText()).isEqualTo("UPLOADED");
        // The client declared content.length; storage is the authority and agrees here —
        // the point is that the value came from HEAD, not from the request body.
        assertThat(confirmed.getBody().get("sizeBytes").asLong()).isEqualTo(content.length);
    }

    @Test
    @Order(5)
    void downloadUrlIsIssuedAndFetchesTheStoredBytes() throws Exception {
        ResponseEntity<JsonNode> response = as(CUSTOMER_USER, HttpMethod.GET,
                "/v1/customers/me/documents/" + idProofDocumentId + "/download-url", null,
                JsonNode.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);

        HttpResponse<String> download = HttpClient.newHttpClient().send(
                HttpRequest.newBuilder(URI.create(response.getBody().get("downloadUrl").asText()))
                        .GET().build(),
                HttpResponse.BodyHandlers.ofString());

        assertThat(download.statusCode()).isEqualTo(200);
        assertThat(download.body()).isEqualTo("a-real-scanned-document");
    }

    @Test
    @Order(6)
    void oneCustomerCannotReadAnothersDocuments() throws Exception {
        as(OTHER_USER, HttpMethod.POST, "/v1/customers", registrationBody("Grace Hopper"),
                JsonNode.class);
        otherUsersDocumentId = uploadDocument(OTHER_USER, "ID_PROOF",
                "grace-id".getBytes(StandardCharsets.UTF_8));

        // Ada asks for Grace's document by id: ownership is checked against the subject.
        ResponseEntity<JsonNode> response = as(CUSTOMER_USER, HttpMethod.GET,
                "/v1/customers/me/documents/" + otherUsersDocumentId + "/download-url", null,
                JsonNode.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    @Order(7)
    void completingTheEvidenceSetAllowsSubmission() throws Exception {
        String addressProofId = uploadDocument(CUSTOMER_USER, "ADDRESS_PROOF",
                "utility-bill".getBytes(StandardCharsets.UTF_8));
        as(CUSTOMER_USER, HttpMethod.POST,
                "/v1/customers/me/documents/" + addressProofId + "/confirm", null, JsonNode.class);

        ResponseEntity<JsonNode> submitted = as(CUSTOMER_USER, HttpMethod.POST,
                "/v1/customers/me/kyc/submit", null, JsonNode.class);

        assertThat(submitted.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(submitted.getBody().get("kycStatus").asText()).isEqualTo("PENDING_REVIEW");
    }

    @Test
    @Order(8)
    void adminSurfaceIsRoleGated() {
        // A normal customer may not read the review queue or decide anyone's KYC.
        assertThat(as(CUSTOMER_USER, HttpMethod.GET, "/v1/customers?kycStatus=PENDING_REVIEW",
                null, JsonNode.class).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(as(CUSTOMER_USER, HttpMethod.POST,
                "/v1/customers/" + customerId + "/kyc/decision", Map.of("approved", true),
                JsonNode.class).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);

        ResponseEntity<JsonNode> queue = asAdmin(ADMIN_USER, HttpMethod.GET,
                "/v1/customers?kycStatus=PENDING_REVIEW", null, JsonNode.class);
        assertThat(queue.getStatusCode()).isEqualTo(HttpStatus.OK);
        List<String> ids = new ArrayList<>();
        queue.getBody().forEach(node -> ids.add(node.get("id").asText()));
        assertThat(ids).contains(customerId);
    }

    @Test
    @Order(9)
    void approvalTransitionsToVerifiedAndCannotBeRedecided() {
        ResponseEntity<JsonNode> decision = asAdmin(ADMIN_USER, HttpMethod.POST,
                "/v1/customers/" + customerId + "/kyc/decision",
                Map.of("approved", true), JsonNode.class);

        assertThat(decision.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(decision.getBody().get("kycStatus").asText()).isEqualTo("VERIFIED");
        assertThat(decision.getBody().get("kycDecidedAt").asText()).isNotBlank();

        // A second click cannot re-decide a verified customer.
        ResponseEntity<JsonNode> again = asAdmin(ADMIN_USER, HttpMethod.POST,
                "/v1/customers/" + customerId + "/kyc/decision",
                Map.of("approved", false, "rejectionReason", "changed my mind"),
                JsonNode.class);
        assertThat(again.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(again.getBody().get("code").asText()).isEqualTo("ILLEGAL_KYC_TRANSITION");
    }

    @Test
    @Order(11)
    void unauthenticatedRequestsAreRejected() {
        assertThat(rest.getForEntity("/v1/customers/me", JsonNode.class).getStatusCode())
                .isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    @Order(10)
    void kycEventsReachKafkaKeyedByCustomerId() throws Exception {
        Properties props = new Properties();
        props.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers());
        props.put(ConsumerConfig.GROUP_ID_CONFIG, "it-" + UUID.randomUUID());
        props.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        props.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        props.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);

        try (KafkaConsumer<String, String> consumer = new KafkaConsumer<>(props)) {
            consumer.subscribe(List.of("fintech.kyc.v1"));
            List<ConsumerRecord<String, String>> consumed = new ArrayList<>();
            await().atMost(Duration.ofSeconds(30)).untilAsserted(() -> {
                consumer.poll(Duration.ofMillis(500)).forEach(consumed::add);
                assertThat(consumed).isNotEmpty();
            });

            List<String> typesForOurCustomer = new ArrayList<>();
            for (ConsumerRecord<String, String> record : consumed) {
                JsonNode envelope = objectMapper.readTree(record.value());
                assertThat(record.key()).isEqualTo(envelope.get("aggregateId").asText());
                if (record.key().equals(customerId)) {
                    typesForOurCustomer.add(envelope.get("type").asText());
                }
            }
            // Ordering matters: registration must precede verification for a customer.
            assertThat(typesForOurCustomer)
                    .containsSubsequence("customer.registered", "customer.kyc_verified");
        }
    }
}
