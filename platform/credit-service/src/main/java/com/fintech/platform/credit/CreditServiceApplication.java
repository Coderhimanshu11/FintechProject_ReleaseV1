package com.fintech.platform.credit;

import com.fintech.platform.credit.config.CreditProperties;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Entity and repository scanning include {@code com.fintech.platform.outbox} so the
 * shared outbox participates in this service's persistence unit — one outbox table per
 * service database, one implementation for the whole platform.
 *
 * <p>Without these two annotations the outbox repository is simply absent and the
 * context fails to start, which is the correct failure: a service that appears healthy
 * but silently publishes no events is far worse than one that refuses to boot.
 */
@SpringBootApplication
@EnableConfigurationProperties(CreditProperties.class)
@EnableScheduling
@EntityScan(basePackages = {"com.fintech.platform.credit", "com.fintech.platform.outbox"})
@EnableJpaRepositories(basePackages = {"com.fintech.platform.credit", "com.fintech.platform.outbox"})
public class CreditServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(CreditServiceApplication.class, args);
    }
}
