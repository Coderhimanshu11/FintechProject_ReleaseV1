package com.fintech.platform.ledger;

import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * Singleton containers shared by every integration test in this module.
 *
 * <p>Deliberately started in a static initializer rather than via {@code @Container}:
 * per-class containers are stopped when their class finishes, but Spring's test context
 * cache keeps earlier contexts alive — their schedulers then hammer a dead database.
 * One set of containers for the whole module is both correct and much faster; Ryuk
 * reaps them at JVM exit.
 */
abstract class PlatformContainers {

    @ServiceConnection
    static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>("postgres:16-alpine");

    @ServiceConnection
    static final KafkaContainer KAFKA =
            new KafkaContainer(DockerImageName.parse("apache/kafka-native:3.8.0"));

    static {
        POSTGRES.start();
        KAFKA.start();
    }
}
