package com.fintech.platform.notification.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.messaging.simp.config.MessageBrokerRegistry;
import org.springframework.web.socket.config.annotation.EnableWebSocketMessageBroker;
import org.springframework.web.socket.config.annotation.StompEndpointRegistry;
import org.springframework.web.socket.config.annotation.WebSocketMessageBrokerConfigurer;

import java.time.Clock;

@Configuration
class NotificationBeansConfig {

    /**
     * A single injected clock. Quiet hours and retry backoff are pure time arithmetic,
     * and arithmetic that cannot be tested at 3 a.m. without waiting until 3 a.m. is
     * untested arithmetic.
     */
    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }
}

/**
 * In-memory STOMP broker for real-time in-app delivery.
 *
 * <p>Deliberately in-memory rather than a broker relay: WebSocket is an optimisation
 * here, never the system of record. The database holds every in-app notification, so a
 * pod restart drops connections but loses no messages — which is why the simplest broker
 * is the right one until horizontal fan-out actually needs Redis.
 */
@Configuration
@EnableWebSocketMessageBroker
class WebSocketConfig implements WebSocketMessageBrokerConfigurer {

    @Override
    public void configureMessageBroker(MessageBrokerRegistry registry) {
        registry.enableSimpleBroker("/queue", "/topic");
        registry.setUserDestinationPrefix("/user");
    }

    @Override
    public void registerStompEndpoints(StompEndpointRegistry registry) {
        // Origins are restricted in production by the ingress; the pattern here keeps
        // local development usable without weakening the deployed configuration.
        registry.addEndpoint("/ws/notifications").setAllowedOriginPatterns("*");
    }
}
