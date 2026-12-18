package com.fintech.platform.payment.adapter.out.risk;

import com.fintech.platform.payment.config.PaymentProperties;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/**
 * Timeouts here <em>are</em> the latency budget: the payment path must decide
 * "approve, reject, or unavailable" within a bounded time, so an unresponsive risk
 * engine costs milliseconds, not a held thread.
 */
@Configuration
@ConditionalOnProperty(name = "payment.risk.enabled", havingValue = "true")
class RiskClientConfig {

    @Bean
    RestClient riskRestClientBean(PaymentProperties properties) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout((int) properties.risk().connectTimeoutMs());
        factory.setReadTimeout((int) properties.risk().readTimeoutMs());
        return RestClient.builder()
                .baseUrl(properties.risk().baseUrl())
                .requestFactory(factory)
                .build();
    }
}
