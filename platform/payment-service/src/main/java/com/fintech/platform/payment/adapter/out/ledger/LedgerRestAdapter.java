package com.fintech.platform.payment.adapter.out.ledger;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fintech.platform.payment.application.port.in.PaymentView;
import com.fintech.platform.payment.application.port.out.LedgerPort;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClientException;

import java.util.List;

/**
 * Translates transport reality into the saga's two-outcome world: a definitive 4xx
 * becomes {@link LedgerRejectedException} (terminal, never retried); everything else —
 * 5xx, timeout, connection refused, open circuit — becomes
 * {@link LedgerUnavailableException} (outcome unknown ⇒ park and recover). The
 * idempotency key {@code pay-{paymentId}} is what makes the re-drive safe.
 */
@Component
class LedgerRestAdapter implements LedgerPort {

    private static final String SOURCE_SERVICE = "payment-service";
    private static final String IDEMPOTENCY_PREFIX = "pay-";

    private final LedgerRestClient client;
    private final ObjectMapper objectMapper;

    LedgerRestAdapter(LedgerRestClient client, ObjectMapper objectMapper) {
        this.client = client;
        this.objectMapper = objectMapper;
    }

    @Override
    public LedgerReceipt post(PaymentView payment) {
        var request = new LedgerRestClient.LedgerEntryRequest(
                IDEMPOTENCY_PREFIX + payment.id(),
                IDEMPOTENCY_PREFIX + payment.id(),
                SOURCE_SERVICE,
                payment.type().name().toLowerCase() + " " + payment.id(),
                List.of(
                        new LedgerRestClient.PostingDto(payment.sourceAccountId(), "DEBIT",
                                payment.amountMinor(), payment.currency()),
                        new LedgerRestClient.PostingDto(payment.destinationAccountId(), "CREDIT",
                                payment.amountMinor(), payment.currency())));
        try {
            LedgerRestClient.LedgerEntryResponse response = client.postEntry(request);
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
            return "LEDGER_REJECTED";
        }
    }
}
