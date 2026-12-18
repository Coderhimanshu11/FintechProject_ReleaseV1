package com.fintech.platform.gateway;

import com.fintech.platform.gateway.config.GatewayProperties;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

/**
 * The platform's single front door.
 *
 * <p>No {@code @EnableScheduling}, no JPA, no Kafka. This service is deliberately
 * stateless: its only state is a Redis counter it can lose without correctness impact.
 * A stateful gateway is a gateway that has to be drained on every deploy.
 */
@SpringBootApplication
@EnableConfigurationProperties(GatewayProperties.class)
public class ApiGatewayApplication {

    public static void main(String[] args) {
        SpringApplication.run(ApiGatewayApplication.class, args);
    }
}
