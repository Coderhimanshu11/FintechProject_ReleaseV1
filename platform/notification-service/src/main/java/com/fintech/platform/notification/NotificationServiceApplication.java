package com.fintech.platform.notification;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Entity and repository scanning include {@code com.fintech.platform.outbox} so the
 * shared outbox participates in this service's persistence unit. Omitting them yields a
 * context that fails to start — the correct failure, since a service that looks healthy
 * while publishing no events is far worse.
 */
@SpringBootApplication
@EnableScheduling
@EntityScan(basePackages = {"com.fintech.platform.notification", "com.fintech.platform.outbox"})
@EnableJpaRepositories(basePackages = {"com.fintech.platform.notification",
        "com.fintech.platform.outbox"})
public class NotificationServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(NotificationServiceApplication.class, args);
    }
}
