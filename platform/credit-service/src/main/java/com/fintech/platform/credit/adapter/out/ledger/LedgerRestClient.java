package com.fintech.platform.credit.adapter.out.ledger;

import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import io.github.resilience4j.retry.annotation.Retry;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.List;
import java.util.UUID;

/**
 * Raw HTTP client to ledger-service, guarded by Resilience4j (configured in
 * application.yml): retry ×3 on transport failures and 5xx only — a 4xx is an answer and
 * is never retried — behind a circuit breaker so a dying ledger sheds load fast.
 *
 * <p>Deliberately a separate bean from the adapter: the annotations are applied by a
 * proxy, and a self-invocation inside one class would silently bypass them.
 */
@Component
class LedgerRestClient {

    static final String RESILIENCE_INSTANCE = "ledger";

    private final RestClient restClient;

    LedgerRestClient(RestClient creditLedgerRestClient) {
        this.restClient = creditLedgerRestClient;
    }

    @Retry(name = RESILIENCE_INSTANCE)
    @CircuitBreaker(name = RESILIENCE_INSTANCE)
    LedgerEntryResponse postEntry(LedgerEntryRequest request) {
        return restClient.post()
                .uri("/v1/entries")
                .body(request)
                .retrieve()
                .body(LedgerEntryResponse.class);
    }

    record LedgerEntryRequest(String entryRef, String idempotencyKey, String sourceService,
                              String description, List<PostingDto> postings) {
    }

    record PostingDto(UUID accountId, String direction, long amountMinor, String currency) {
    }

    record LedgerEntryResponse(UUID entryId, String entryRef, boolean replay) {
    }
}
