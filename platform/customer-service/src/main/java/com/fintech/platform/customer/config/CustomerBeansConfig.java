package com.fintech.platform.customer.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

@Configuration
class CustomerBeansConfig {

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }
}
