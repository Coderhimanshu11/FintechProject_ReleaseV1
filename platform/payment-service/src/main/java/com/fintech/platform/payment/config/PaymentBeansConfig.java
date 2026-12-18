package com.fintech.platform.payment.config;

import com.fintech.platform.payment.domain.service.LimitPolicy;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

@Configuration
class PaymentBeansConfig {

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }

    @Bean
    LimitPolicy limitPolicy(PaymentProperties properties) {
        return new LimitPolicy(properties.limits().maxPerPaymentMinor(),
                properties.limits().dailyCapMinor());
    }
}
