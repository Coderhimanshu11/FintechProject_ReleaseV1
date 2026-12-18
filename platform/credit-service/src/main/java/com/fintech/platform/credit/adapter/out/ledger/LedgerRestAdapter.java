package com.fintech.platform.credit.adapter.out.ledger;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fintech.platform.credit.application.port.out.LedgerPort;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClientException;

import java.util.List;

/**
 * Collapses transport reality into the saga's two-outcome world.
 *
 * <p>A definitive 4xx becomes {@link LedgerRejectedException} — the ledger decided, and
 * repeating the request just repeats the decision. Everything else (5xx, timeout,
 * connection refused, open circuit) becomes {@link LedgerUnavailableException}, meaning
 * <em>the outcome is unknown</em>. That distinction is the entire reason this platform
 * cannot pay a customer twice, so it is drawn here, once, rather than at each call site.
 */
@Component
class LedgerRestAdapter implements LedgerPort {

    private static final String SOURCE_SERVICE = "credit-service";

    private final LedgerRestClient client;
    private final ObjectMapper objectMapper;

    LedgerRestAdapter(LedgerRestClient client, ObjectMapper objectMapper) {
        this.client = client;
        this.objectMapper = objectMapper;
    }

    @Override
    public LedgerReceipt post(PostingRequest request) {
        var entry = new LedgerRestClient.LedgerEntryRequest(
                request.entryRef(),
                // The entryRef doubles as the ledger idempotency key: it is derived from
                // the business fact, so a re-drive presents the identical key.
                request.entryRef(),
                SOURCE_SERVICE,
                request.description(),
                List.of(
                        new LedgerRestClient.PostingDto(request.sourceAccountId(), "DEBIT",
                                request.amountMinor(), request.currency()),
                        new LedgerRestClient.PostingDto(request.destinationAccountId(), "CREDIT",
                                request.amountMinor(), request.currency())));
        try {
            LedgerRestClient.LedgerEntryResponse response = client.postEntry(entry);
            return new LedgerReceipt(response.entryId());
        } catch (HttpClientErrorException e) {
            throw new LedgerRejectedException(problemCode(e), e.getMessage());
        } catch (CallNotPermittedException e) {
            throw new LedgerUnavailableException("ledger circuit open", e);
        } catch (RestClientException e) {
            throw new LedgerUnavailableException("ledger unreachable: " + e.getMessage(), e);
        }
    }

    private String problemCode(HttpClientErrorException e) {
        try {
            JsonNode problem = objectMapper.readTree(e.getResponseBodyAsString());
            JsonNode code = problem.get("code");
            return code != null ? code.asText() : "LEDGER_REJECTED";
        } catch (Exception parseFailure) {
            // A rejection we cannot parse is still a rejection. Falling back to
            // "unavailable" here would turn a hard no into an endless re-drive.
            return "LEDGER_REJECTED";
        }
    }
}
