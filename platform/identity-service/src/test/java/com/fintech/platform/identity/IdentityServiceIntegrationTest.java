package com.fintech.platform.identity;

import com.fasterxml.jackson.databind.JsonNode;
import com.fintech.platform.identity.domain.crypto.Base32;
import com.fintech.platform.identity.domain.crypto.Totp;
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
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Full authentication flows against a real Postgres: registration, login, refresh
 * rotation, reuse detection, TOTP MFA (codes computed client-side with the same RFC
 * implementation the server uses), recovery codes, client credentials, and — most
 * importantly for the platform — that a token validates against nothing but the
 * published JWKS, which is the contract every other service depends on.
 */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "management.tracing.sampling.probability=0.0",
        "logging.structured.format.console="
})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class IdentityServiceIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

    @Autowired
    private TestRestTemplate rest;

    private static final String PASSWORD = "TestOnly-Password-2026!";
    private String accessToken;
    private String refreshToken;

    // --- helpers ---

    private ResponseEntity<JsonNode> post(String path, Map<String, ?> body) {
        return rest.postForEntity(path, body, JsonNode.class);
    }

    private ResponseEntity<JsonNode> postAuthed(String path, Map<String, ?> body, String token) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setBearerAuth(token);
        return rest.exchange(path, HttpMethod.POST, new HttpEntity<>(body, headers), JsonNode.class);
    }

    private ResponseEntity<JsonNode> getAuthed(String path, String token) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        return rest.exchange(path, HttpMethod.GET, new HttpEntity<>(headers), JsonNode.class);
    }

    // --- scenarios ---

    @Test
    @Order(1)
    void registerIssuesUsableTokenPair() {
        ResponseEntity<JsonNode> response = post("/v1/auth/register", Map.of(
                "username", "alice", "email", "alice@example.com", "password", PASSWORD));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        accessToken = response.getBody().get("accessToken").asText();
        refreshToken = response.getBody().get("refreshToken").asText();
        assertThat(accessToken).isNotBlank();

        JsonNode me = getAuthed("/v1/users/me", accessToken).getBody();
        assertThat(me.get("username").asText()).isEqualTo("alice");
        assertThat(me.get("roles").get(0).asText()).isEqualTo("USER");
    }

    @Test
    @Order(2)
    void duplicateRegistrationConflicts() {
        ResponseEntity<JsonNode> response = post("/v1/auth/register", Map.of(
                "username", "alice", "email", "other@example.com", "password", PASSWORD));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(response.getBody().get("code").asText()).isEqualTo("USER_EXISTS");
    }

    @Test
    @Order(3)
    void badCredentialsAreUniformlyUnauthorized() {
        ResponseEntity<JsonNode> wrongPassword = post("/v1/auth/login",
                Map.of("username", "alice", "password", "not-the-password"));
        ResponseEntity<JsonNode> unknownUser = post("/v1/auth/login",
                Map.of("username", "ghost", "password", PASSWORD));

        assertThat(wrongPassword.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(unknownUser.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(unknownUser.getBody().get("detail").asText())
                .isEqualTo(wrongPassword.getBody().get("detail").asText());
    }

    @Test
    @Order(4)
    void accessTokenValidatesAgainstPublishedJwksOnly() {
        // The cross-service contract: a resource server that knows only the JWKS URL
        // must be able to validate our tokens with no shared secret.
        String jwksUri = rest.getRootUri() + "/.well-known/jwks.json";
        Jwt decoded = NimbusJwtDecoder.withJwkSetUri(jwksUri).build().decode(accessToken);

        assertThat(decoded.getClaimAsString("token_use")).isEqualTo("access");
        assertThat(decoded.getClaimAsString("preferred_username")).isEqualTo("alice");
        assertThat(decoded.getClaimAsStringList("roles")).containsExactly("USER");
        assertThat(decoded.getExpiresAt()).isAfter(Instant.now());
    }

    @Test
    @Order(5)
    void refreshRotatesAndOldTokenReuseRevokesFamily() {
        ResponseEntity<JsonNode> rotated = post("/v1/auth/refresh",
                Map.of("refreshToken", refreshToken));
        assertThat(rotated.getStatusCode()).isEqualTo(HttpStatus.OK);
        String newRefresh = rotated.getBody().get("refreshToken").asText();
        assertThat(newRefresh).isNotEqualTo(refreshToken);

        // Replaying the consumed token is the theft signal: 401 + family revoked.
        ResponseEntity<JsonNode> replay = post("/v1/auth/refresh",
                Map.of("refreshToken", refreshToken));
        assertThat(replay.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(replay.getBody().get("code").asText()).isEqualTo("TOKEN_REUSED");

        // ...and the legitimately-rotated token is dead too — the whole session is gone.
        ResponseEntity<JsonNode> afterRevocation = post("/v1/auth/refresh",
                Map.of("refreshToken", newRefresh));
        assertThat(afterRevocation.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    @Order(6)
    void mfaEnrollmentActivationAndChallengeFlow() {
        // Fresh session (previous family was revoked by the reuse test).
        JsonNode login = post("/v1/auth/login",
                Map.of("username", "alice", "password", PASSWORD)).getBody();
        String token = login.get("tokens").get("accessToken").asText();

        JsonNode enrollment = postAuthed("/v1/mfa/totp/enroll", Map.of(), token).getBody();
        String secret = enrollment.get("secret").asText();
        List<String> recoveryCodes = new java.util.ArrayList<>();
        enrollment.get("recoveryCodes").forEach(node -> recoveryCodes.add(node.asText()));
        assertThat(recoveryCodes).hasSize(8);
        assertThat(enrollment.get("otpauthUri").asText()).startsWith("otpauth://totp/");

        String code = Totp.codeAt(Base32.decode(secret), Instant.now());
        assertThat(postAuthed("/v1/mfa/totp/activate", Map.of("code", code), token)
                .getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);

        // Login now yields a challenge instead of tokens.
        JsonNode challenge = post("/v1/auth/login",
                Map.of("username", "alice", "password", PASSWORD)).getBody();
        assertThat(challenge.get("mfaRequired").asBoolean()).isTrue();
        assertThat(challenge.has("tokens")).isFalse();
        String mfaToken = challenge.get("mfaToken").asText();

        // An MFA-pending token must not open resource endpoints.
        assertThat(getAuthed("/v1/users/me", mfaToken).getStatusCode())
                .isEqualTo(HttpStatus.UNAUTHORIZED);

        // Wrong code rejected; correct code completes the login.
        assertThat(post("/v1/auth/mfa/verify", Map.of("mfaToken", mfaToken, "code", "000000"))
                .getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        JsonNode verified = post("/v1/auth/mfa/verify", Map.of("mfaToken", mfaToken,
                "code", Totp.codeAt(Base32.decode(secret), Instant.now()))).getBody();
        assertThat(verified.get("accessToken").asText()).isNotBlank();

        // Recovery code works exactly once.
        String recoveryCode = recoveryCodes.get(0);
        String secondChallenge = post("/v1/auth/login",
                Map.of("username", "alice", "password", PASSWORD)).getBody().get("mfaToken").asText();
        assertThat(post("/v1/auth/mfa/verify",
                Map.of("mfaToken", secondChallenge, "code", recoveryCode))
                .getStatusCode()).isEqualTo(HttpStatus.OK);

        String thirdChallenge = post("/v1/auth/login",
                Map.of("username", "alice", "password", PASSWORD)).getBody().get("mfaToken").asText();
        assertThat(post("/v1/auth/mfa/verify",
                Map.of("mfaToken", thirdChallenge, "code", recoveryCode))
                .getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    @Order(7)
    void clientCredentialsIssueScopedServiceTokens() {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_FORM_URLENCODED);
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("grant_type", "client_credentials");
        form.add("client_id", "payment-service");
        form.add("client_secret", "dev-payment-secret");

        ResponseEntity<JsonNode> response = rest.postForEntity("/v1/oauth/token",
                new HttpEntity<>(form, headers), JsonNode.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody().get("scope").asText()).contains("ledger:post");

        Jwt decoded = NimbusJwtDecoder.withJwkSetUri(rest.getRootUri() + "/.well-known/jwks.json")
                .build().decode(response.getBody().get("accessToken").asText());
        assertThat(decoded.getSubject()).isEqualTo("payment-service");
        assertThat(decoded.getClaimAsString("token_use")).isEqualTo("client");

        form.set("client_secret", "wrong-secret");
        assertThat(rest.postForEntity("/v1/oauth/token", new HttpEntity<>(form, headers),
                JsonNode.class).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    @Order(8)
    void unauthenticatedAccessIsRejected() {
        assertThat(rest.getForEntity("/v1/users/me", JsonNode.class).getStatusCode())
                .isEqualTo(HttpStatus.UNAUTHORIZED);
    }
}
