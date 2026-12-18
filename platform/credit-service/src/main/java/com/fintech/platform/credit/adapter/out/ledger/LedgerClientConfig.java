package com.fintech.platform.credit.adapter.out.ledger;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/**
 * Ledger HTTP client with explicit timeouts.
 *
 * <p>An unbounded read timeout is an availability bug, not a convenience: the saga has to
 * decide "activate or park" promptly, and a hung socket holds a thread while the customer
 * waits for money that may or may not have moved.
 */
@Configuration
class LedgerClientConfig {

    @Bean
    RestClient creditLedgerRestClient(
            @Value("${credit.ledger.base-url}") String baseUrl,
            @Value("${credit.ledger.connect-timeout-ms:1000}") int connectTimeoutMs,
            @Value("${credit.ledger.read-timeout-ms:3000}") int readTimeoutMs) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(connectTimeoutMs);
        factory.setReadTimeout(readTimeoutMs);
        return RestClient.builder()
                .baseUrl(baseUrl)
                .requestFactory(factory)
                .build();
    }
}
