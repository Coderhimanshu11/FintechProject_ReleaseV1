package com.fintech.platform.payment.adapter.out.ledger;

import com.fintech.platform.payment.config.PaymentProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;

import java.time.Clock;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Fetches and caches a client-credentials token for calling ledger-service. Cached
 * until shortly before expiry so identity-service is not on the payment hot path; a
 * fetch failure surfaces as a ledger outage, which the saga already handles by parking
 * (never by double-posting or silently proceeding unauthenticated).
 */
@Component
@ConditionalOnProperty(name = "payment.security.enabled", havingValue = "true")
class ServiceTokenProvider {

    private static final Logger log = LoggerFactory.getLogger(ServiceTokenProvider.class);
    private static final long REFRESH_SKEW_SECONDS = 30;

    private final RestClient identityClient;
    private final PaymentProperties properties;
    private final Clock clock;
    private final AtomicReference<CachedToken> cache = new AtomicReference<>();

    ServiceTokenProvider(PaymentProperties properties, Clock clock) {
        this.properties = properties;
        this.clock = clock;
        this.identityClient = RestClient.builder()
                .baseUrl(properties.security().identityBaseUrl())
                .build();
    }

    String currentToken() {
        CachedToken cached = cache.get();
        if (cached != null && cached.expiresAt().isAfter(clock.instant())) {
            return cached.token();
        }
        return fetchAndCache();
    }

    private synchronized String fetchAndCache() {
        CachedToken cached = cache.get();
        if (cached != null && cached.expiresAt().isAfter(clock.instant())) {
            return cached.token();
        }
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("grant_type", "client_credentials");
        form.add("client_id", properties.security().clientId());
        form.add("client_secret", properties.security().clientSecret());

        TokenResponse response = identityClient.post()
                .uri("/v1/oauth/token")
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .body(form)
                .retrieve()
                .body(TokenResponse.class);
        if (response == null || response.accessToken() == null) {
            throw new IllegalStateException("identity-service returned no access token");
        }
        Instant expiresAt = clock.instant()
                .plusSeconds(Math.max(1, response.expiresInSeconds() - REFRESH_SKEW_SECONDS));
        cache.set(new CachedToken(response.accessToken(), expiresAt));
        log.debug("Refreshed service token, valid until {}", expiresAt);
        return response.accessToken();
    }

    private record CachedToken(String token, Instant expiresAt) {
    }

    private record TokenResponse(String accessToken, String tokenType, long expiresInSeconds,
                                 String scope) {
    }
}
