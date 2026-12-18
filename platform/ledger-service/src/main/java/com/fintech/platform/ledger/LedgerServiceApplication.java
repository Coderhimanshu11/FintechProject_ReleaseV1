package com.fintech.platform.ledger;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Entity and repository scanning include {@code com.fintech.platform.outbox} so the
 * shared outbox participates in this service's persistence unit — one outbox table per
 * service database, one implementation for the whole platform.
 */
@SpringBootApplication
@ConfigurationPropertiesScan
@EnableScheduling
@EntityScan(basePackages = {"com.fintech.platform.ledger", "com.fintech.platform.outbox"})
@EnableJpaRepositories(basePackages = {"com.fintech.platform.ledger", "com.fintech.platform.outbox"})
public class LedgerServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(LedgerServiceApplication.class, args);
    }
}
