package com.fintech.platform.notification.adapter.out.delivery;

import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * Raw HTTP client to the email provider, behind a circuit breaker.
 *
 * <p>No {@code @Retry} here on purpose: retries are owned by
 * {@code NotificationDispatcher} and persisted in {@code next_attempt_at}, on a schedule
 * measured in hours. An in-process retry would duplicate that policy on a scale of
 * milliseconds and hold a thread while doing it.
 *
 * <p>A separate bean from the adapter so the annotation proxy actually applies —
 * self-invocation inside one class silently bypasses it.
 */
@Component
class EmailProviderClient {

    static final String RESILIENCE_INSTANCE = "emailProvider";

    private final RestClient restClient;

    EmailProviderClient(RestClient emailProviderRestClient) {
        this.restClient = emailProviderRestClient;
    }

    @CircuitBreaker(name = RESILIENCE_INSTANCE)
    String send(String notificationId, String recipientId, String subject, String body) {
        SendResponse response = restClient.post()
                .uri("/v1/messages")
                // The provider's own idempotency key, derived from our notification id:
                // a resend after an unknown outcome is deduplicated on their side too.
                .header("Idempotency-Key", notificationId)
                .body(new SendRequest(recipientId, subject, body))
                .retrieve()
                .body(SendResponse.class);
        // Fall back to our own id when the provider does not return one: the field is
        // for reconciliation, and a null there would lose the only handle we have.
        if (response == null || response.messageId() == null) {
            return notificationId;
        }
        return response.messageId();
    }

    record SendRequest(String recipientId, String subject, String body) {
    }

    record SendResponse(String messageId) {
    }
}

@Configuration
class EmailProviderConfig {

    /**
     * Explicit timeouts: an unbounded read timeout on a third-party API is an
     * availability bug, and the sweep must move on to the next message rather than
     * holding a thread against a hung provider.
     */
    @Bean
    RestClient emailProviderRestClient(
            @Value("${notification.email.base-url}") String baseUrl,
            @Value("${notification.email.connect-timeout-ms:1000}") int connectTimeoutMs,
            @Value("${notification.email.read-timeout-ms:5000}") int readTimeoutMs) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(connectTimeoutMs);
        factory.setReadTimeout(readTimeoutMs);
        return RestClient.builder().baseUrl(baseUrl).requestFactory(factory).build();
    }
}
