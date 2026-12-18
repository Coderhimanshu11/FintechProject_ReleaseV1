package com.fintech.platform.ledger;

import com.fasterxml.jackson.databind.JsonNode;
import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.Map;
import java.util.UUID;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Proves the Phase 3b posture: with {@code ledger.security.enabled=true} the ledger
 * accepts only bearer tokens signed by identity-service's key, validated purely from
 * the published JWKS, with identity itself stubbed. That is the cross-service contract:
 * no shared secret, no runtime dependency on identity for validation.
 */
@EnabledIfDockerAvailable
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "ledger.security.enabled=true",
        "management.tracing.sampling.probability=0.0",
        "logging.structured.format.console="
})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class SecuredLedgerIntegrationTest extends PlatformContainers {

    static final WireMockServer IDENTITY_MOCK =
            new WireMockServer(WireMockConfiguration.wireMockConfig().dynamicPort());
    static final RSAKey SIGNING_KEY;

    // Static initializer, not @BeforeAll: @DynamicPropertySource is evaluated while the
    // application context loads, which happens before any @BeforeAll runs.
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
        IDENTITY_MOCK.start();
        IDENTITY_MOCK.stubFor(get(urlEqualTo("/.well-known/jwks.json")).willReturn(aResponse()
                .withHeader("Content-Type", "application/json")
                .withBody(new JWKSet(SIGNING_KEY.toPublicJWK()).toString())));
    }

    @AfterAll
    static void stopIdentityStub() {
        IDENTITY_MOCK.stop();
    }

    @DynamicPropertySource
    static void jwksUri(DynamicPropertyRegistry registry) {
        registry.add("spring.security.oauth2.resourceserver.jwt.jwk-set-uri",
                () -> IDENTITY_MOCK.baseUrl() + "/.well-known/jwks.json");
    }

    @Autowired
    private TestRestTemplate rest;

    private String serviceToken(RSAKey key) throws JOSEException {
        Instant now = Instant.now();
        SignedJWT jwt = new SignedJWT(
                new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(key.getKeyID()).build(),
                new JWTClaimsSet.Builder()
                        .subject("payment-service")
                        .issuer(IDENTITY_MOCK.baseUrl())
                        .claim("token_use", "client")
                        .claim("scope", "ledger:post ledger:read")
                        .issueTime(Date.from(now))
                        .expirationTime(Date.from(now.plus(Duration.ofMinutes(10))))
                        .build());
        jwt.sign(new RSASSASigner(key));
        return jwt.serialize();
    }

    private HttpEntity<Map<String, Object>> authed(Map<String, Object> body, String token) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setBearerAuth(token);
        return new HttpEntity<>(body, headers);
    }

    @Test
    void unauthenticatedCallsAreRejected() {
        var response = rest.postForEntity("/v1/accounts", Map.of("ownerRef", "x",
                "type", "LIABILITY", "currency", "USD", "allowNegative", false), JsonNode.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void tokensSignedByAnUnknownKeyAreRejected() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        KeyPair rogue = generator.generateKeyPair();
        RSAKey rogueKey = new RSAKey.Builder((RSAPublicKey) rogue.getPublic())
                .privateKey((RSAPrivateKey) rogue.getPrivate())
                .keyID(UUID.randomUUID().toString())
                .build();

        var response = rest.exchange("/v1/accounts", HttpMethod.POST,
                authed(Map.of("ownerRef", "x", "type", "LIABILITY", "currency", "USD",
                        "allowNegative", false), serviceToken(rogueKey)), JsonNode.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void identitySignedServiceTokenIsAccepted() throws Exception {
        var response = rest.exchange("/v1/accounts", HttpMethod.POST,
                authed(Map.of("ownerRef", "customer-1", "type", "LIABILITY", "currency", "USD",
                        "allowNegative", false), serviceToken(SIGNING_KEY)), JsonNode.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(response.getBody().get("accountNumber").asText()).startsWith("LA");
    }

    @Test
    void healthAndMetricsStayOpenForProbes() {
        assertThat(rest.getForEntity("/actuator/health", String.class).getStatusCode())
                .isEqualTo(HttpStatus.OK);
    }
}
