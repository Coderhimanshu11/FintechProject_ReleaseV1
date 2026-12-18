package com.fintech.platform.intelligence.config;

import com.fintech.platform.intelligence.domain.rules.RuleEngine;
import com.fintech.platform.intelligence.domain.rules.RuleThresholds;
import com.fintech.platform.intelligence.domain.rules.Rules;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

@Configuration
class IntelligenceBeansConfig {

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }

    @Bean
    RuleThresholds ruleThresholds(IntelligenceProperties properties) {
        IntelligenceProperties.Rules rules = properties.rules();
        return new RuleThresholds(rules.velocityCountPerHour(),
                rules.velocityAmountPerHourMinor(), rules.largeAmountMinor(),
                rules.amountAnomalyMultiplier(), rules.reviewScore(), rules.rejectScore());
    }

    @Bean
    RuleEngine ruleEngine(RuleThresholds thresholds) {
        return new RuleEngine(Rules.standard(thresholds), thresholds);
    }
}
