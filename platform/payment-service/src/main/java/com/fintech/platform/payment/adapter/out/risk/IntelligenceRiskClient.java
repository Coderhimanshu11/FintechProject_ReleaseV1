package com.fintech.platform.payment.adapter.out.risk;

import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.UUID;

/**
 * HTTP call to intelligence-service, circuit-broken and <em>never retried</em>: a retry
 * inside a 50 ms budget is a fantasy, and a slow risk engine must shed load rather than
 * amplify it.
 */
@Component
class IntelligenceRiskClient {

    static final String RESILIENCE_INSTANCE = "risk";

    private final RestClient restClient;

    IntelligenceRiskClient(RestClient riskRestClientBean) {
        this.restClient = riskRestClientBean;
    }

    @CircuitBreaker(name = RESILIENCE_INSTANCE)
    AssessResponse assess(AssessRequest request) {
        return restClient.post()
                .uri("/v1/risk/assess")
                .body(request)
                .retrieve()
                .body(AssessResponse.class);
    }

    record AssessRequest(UUID paymentId, UUID accountId, UUID counterpartyAccountId,
                         long amountMinor, String currency) {
    }

    record AssessResponse(UUID paymentId, String decision, int score, String reason) {
    }
}
