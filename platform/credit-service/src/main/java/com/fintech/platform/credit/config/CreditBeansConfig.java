package com.fintech.platform.credit.config;

import com.fintech.platform.credit.domain.service.EligibilityPolicy;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

@Configuration
class CreditBeansConfig {

    /**
     * A single injected clock. Nothing in this service may call {@code Instant.now()} or
     * {@code LocalDate.now()} directly: due dates, accrual dates, and overdue transitions
     * are all date arithmetic, and a test that cannot control time cannot test any of it.
     */
    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }

    /**
     * The underwriting rule table, built from configuration so a policy change is a
     * config change rather than a code review.
     */
    @Bean
    EligibilityPolicy eligibilityPolicy(CreditProperties properties) {
        CreditProperties.Lending lending = properties.lending();
        return new EligibilityPolicy(lending.maxPrincipalMinor(), lending.maxDebtToIncomeBp(),
                lending.minRiskScore());
    }
}
