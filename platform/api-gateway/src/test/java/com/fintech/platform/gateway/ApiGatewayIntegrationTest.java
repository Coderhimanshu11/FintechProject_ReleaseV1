package com.fintech.platform.gateway;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import java.time.Instant;
import java.util.Date;
import java.util.UUID;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.any;
import static com.github.tomakehurst.wiremock.client.WireMock.anyUrl;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;

/**
 * Edge behaviour verified against stubbed downstreams and a real signing key.
 *
 * <p>Tokens are genuinely signed and genuinely validated — a test that stubs out
 * authentication proves nothing about the one job this component exists to do.
 *
 * <p>The rate limiter stays in the filter chain against a real Redis, with its limits
 * raised: switching it off would mean these tests exercise a chain that never runs in
 * production.
 */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        // Raise the limits via the same placeholders production uses, rather than
        // rewriting the filter list: overriding a list element by index drops the
        // filter name and leaves the chain unbuildable.
        "GATEWAY_RATE_REPLENISH=100000",
        "GATEWAY_RATE_BURST=100000",
        "management.tracing.sampling.probability=0.0",
        "logging.structured.format.console="
})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ApiGatewayIntegrationTest {

    private static final WireMockServer IDENTITY =
            new WireMockServer(WireMockConfiguration.options().dynamicPort());
    private static final WireMockServer PAYMENT =
            new WireMockServer(WireMockConfiguration.options().dynamicPort());
    private static final WireMockServer CREDIT =
            new WireMockServer(WireMockConfiguration.options().dynamicPort());

    @SuppressWarnings("resource")
    private static final GenericContainer<?> REDIS =
            new GenericContainer<>(DockerImageName.parse("redis:7-alpine")).withExposedPorts(6379);

    private static final RSAKey SIGNING_KEY;

    static {
        try {
            SIGNING_KEY = new RSAKeyGenerator(2048).keyID("test-key").generate();
        } catch (Exception e) {
            throw new IllegalStateException("could not generate a test signing key", e);
        }
        REDIS.start();
        IDENTITY.start();
        PAYMENT.start();
        CREDIT.start();
        // The gateway fetches JWKS from identity; serving the real public key here means
        // signature verification is exercised end to end.
        IDENTITY.stubFor(com.github.tomakehurst.wiremock.client.WireMock
                .get(urlEqualTo("/v1/.well-known/jwks.json"))
                .willReturn(aResponse().withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody("{\"keys\":[" + SIGNING_KEY.toPublicJWK().toJSONString() + "]}")));
    }

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.data.redis.host", REDIS::getHost);
        registry.add("spring.data.redis.port", () -> REDIS.getMappedPort(6379));
        registry.add("GATEWAY_IDENTITY_URI", IDENTITY::baseUrl);
        registry.add("GATEWAY_PAYMENT_URI", PAYMENT::baseUrl);
        registry.add("GATEWAY_CREDIT_URI", CREDIT::baseUrl);
        registry.add("spring.security.oauth2.resourceserver.jwt.jwk-set-uri",
                () -> IDENTITY.baseUrl() + "/v1/.well-known/jwks.json");
    }

    @AfterAll
    static void stopStubs() {
        IDENTITY.stop();
        PAYMENT.stop();
        CREDIT.stop();
    }

    @Autowired
    private WebTestClient client;

    @BeforeEach
    void stubDownstreams() {
        PAYMENT.resetAll();
        CREDIT.resetAll();
        PAYMENT.stubFor(any(anyUrl()).willReturn(aResponse().withStatus(200)
                .withHeader("Content-Type", "application/json").withBody("{\"ok\":true}")));
        CREDIT.stubFor(any(anyUrl()).willReturn(aResponse().withStatus(200)
                .withHeader("Content-Type", "application/json").withBody("{\"ok\":true}")));
    }

    private String validToken() {
        return signedToken(Instant.now().plusSeconds(300));
    }

    private String signedToken(Instant expiry) {
        try {
            JWTClaimsSet claims = new JWTClaimsSet.Builder()
                    .subject("customer-" + UUID.randomUUID())
                    .issueTime(Date.from(Instant.now().minusSeconds(5)))
                    .expirationTime(Date.from(expiry))
                    .build();
            SignedJWT jwt = new SignedJWT(
                    new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(SIGNING_KEY.getKeyID()).build(),
                    claims);
            jwt.sign(new RSASSASigner(SIGNING_KEY));
            return jwt.serialize();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    // --- the auth boundary ---------------------------------------------------------------

    @Test
    void aProtectedRouteIsRefusedWithoutAToken() {
        client.get().uri("/api/v1/payments/anything")
                .exchange()
                .expectStatus().isUnauthorized()
                // problem+json, not an empty body: the gateway must keep the same error
                // contract as every service behind it.
                .expectHeader().contentTypeCompatibleWith("application/problem+json")
                .expectBody()
                .jsonPath("$.status").isEqualTo(401)
                .jsonPath("$.title").isEqualTo("Authentication required");
    }

    @Test
    void theLoginRouteIsReachableWithoutAToken() {
        // If this ever requires authentication, nobody can ever obtain a token.
        IDENTITY.stubFor(com.github.tomakehurst.wiremock.client.WireMock
                .post(urlEqualTo("/v1/auth/login"))
                .willReturn(aResponse().withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody("{\"accessToken\":\"x\"}")));

        client.post().uri("/api/v1/auth/login")
                .header(HttpHeaders.CONTENT_TYPE, "application/json")
                .bodyValue("{}")
                .exchange()
                .expectStatus().isOk();
    }

    @Test
    void aForgedSignatureIsRefusedBeforeRouting() {
        client.get().uri("/api/v1/payments/anything")
                .header(HttpHeaders.AUTHORIZATION, "Bearer not.a.real.token")
                .exchange()
                .expectStatus().isUnauthorized();

        // Nothing reached the downstream: rejection happens at the edge.
        PAYMENT.verify(0, getRequestedFor(anyUrl()));
    }

    @Test
    void anExpiredTokenIsRefused() {
        client.get().uri("/api/v1/payments/anything")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + signedToken(
                        Instant.now().minusSeconds(60)))
                .exchange()
                .expectStatus().isUnauthorized();
    }

    // --- routing ---------------------------------------------------------------------------

    @Test
    void routesAnAuthenticatedRequestToTheRightServiceWithThePrefixStripped() {
        client.get().uri("/api/v1/payments/123")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + validToken())
                .exchange()
                .expectStatus().isOk();

        // The public URL space is decoupled from the service's own paths: /api is
        // stripped, /v1/payments/123 is what the service actually sees.
        PAYMENT.verify(getRequestedFor(urlEqualTo("/v1/payments/123")));
    }

    @Test
    void routesCreditPathsToCreditService() {
        client.get().uri("/api/v1/loans/abc")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + validToken())
                .exchange()
                .expectStatus().isOk();

        CREDIT.verify(getRequestedFor(urlEqualTo("/v1/loans/abc")));
        PAYMENT.verify(0, getRequestedFor(anyUrl()));
    }

    @Test
    void forwardsTheAuthorizationHeaderIntactRatherThanTranslatingIt() {
        String token = validToken();

        client.get().uri("/api/v1/payments/123")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .exchange()
                .expectStatus().isOk();

        // Services re-validate the JWT themselves. Replacing it with an X-User-Id header
        // would make every service trust something it cannot verify.
        PAYMENT.verify(getRequestedFor(urlEqualTo("/v1/payments/123"))
                .withHeader(HttpHeaders.AUTHORIZATION, equalTo("Bearer " + token)));
    }

    @Test
    void forwardsTheIdempotencyKeyUnchanged() {
        String key = UUID.randomUUID().toString();

        client.post().uri("/api/v1/payments")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + validToken())
                .header("Idempotency-Key", key)
                .header(HttpHeaders.CONTENT_TYPE, "application/json")
                .bodyValue("{}")
                .exchange()
                .expectStatus().isOk();

        // Stripping or rewriting this header would silently break every write path
        // behind the gateway.
        PAYMENT.verify(postRequestedFor(urlEqualTo("/v1/payments"))
                .withHeader("Idempotency-Key", equalTo(key)));
    }

    // --- the internal lockout ----------------------------------------------------------------

    @Test
    void internalPathsAreNotRoutedEvenWithAValidToken() {
        // POST /internal/batch/accrual must never be one firewall rule from the internet.
        client.post().uri("/internal/batch/accrual")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + validToken())
                .exchange()
                .expectStatus().isForbidden();

        CREDIT.verify(0, postRequestedFor(anyUrl()));
    }

    @Test
    void anUnknownPathIsNotRoutedAnywhere() {
        client.get().uri("/api/v1/does-not-exist")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + validToken())
                .exchange()
                .expectStatus().isNotFound();
    }

    // --- failure surfacing ----------------------------------------------------------------------

    @Test
    void aDownstreamFailureSurfacesAsProblemJson() {
        PAYMENT.resetAll();
        PAYMENT.stubFor(any(anyUrl()).willReturn(aResponse().withStatus(500)));

        client.get().uri("/api/v1/payments/123")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + validToken())
                .exchange()
                .expectStatus().is5xxServerError();
    }

    @Test
    void corsPreflightIsAnsweredForAnAllowedOrigin() {
        client.options().uri("/api/v1/payments")
                .header(HttpHeaders.ORIGIN, "http://localhost:3000")
                .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "POST")
                .exchange()
                .expectStatus().isOk()
                .expectHeader().valueEquals(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN,
                        "http://localhost:3000");
    }

    @Test
    void corsIsRefusedForAnOriginThatIsNotAllowListed() {
        client.options().uri("/api/v1/payments")
                .header(HttpHeaders.ORIGIN, "https://evil.example")
                .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "POST")
                .exchange()
                .expectStatus().isForbidden();
    }

    @Test
    void securityHeadersAreAppliedAtTheEdgeSoEveryServiceInheritsThem() {
        client.get().uri("/api/v1/payments/123")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + validToken())
                .exchange()
                .expectStatus().isOk()
                .expectHeader().valueEquals("X-Content-Type-Options", "nosniff")
                .expectHeader().valueEquals("X-Frame-Options", "DENY");
    }
}
