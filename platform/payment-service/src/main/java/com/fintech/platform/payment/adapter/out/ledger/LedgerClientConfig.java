package com.fintech.platform.payment.adapter.out.ledger;

import com.fintech.platform.payment.config.PaymentProperties;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/**
 * Ledger HTTP client with explicit timeouts — an unbounded read timeout is an
 * availability bug: the saga must decide "park or fail" quickly, not hang threads.
 * When platform security is on, every request carries a client-credentials bearer
 * token obtained from identity-service.
 */
@Configuration
class LedgerClientConfig {

    @Bean
    RestClient ledgerRestClientBean(PaymentProperties properties,
                                    ObjectProvider<ServiceTokenProvider> tokenProvider) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout((int) properties.ledger().connectTimeoutMs());
        factory.setReadTimeout((int) properties.ledger().readTimeoutMs());
        RestClient.Builder builder = RestClient.builder()
                .baseUrl(properties.ledger().baseUrl())
                .requestFactory(factory);

        ServiceTokenProvider tokens = tokenProvider.getIfAvailable();
        if (tokens != null) {
            builder.requestInterceptor((request, body, execution) -> {
                request.getHeaders().setBearerAuth(tokens.currentToken());
                return execution.execute(request, body);
            });
        }
        return builder.build();
    }
}
