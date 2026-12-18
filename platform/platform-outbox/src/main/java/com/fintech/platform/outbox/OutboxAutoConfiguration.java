package com.fintech.platform.outbox;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.tracing.Tracer;
import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.KafkaTemplate;

import java.time.Clock;

/**
 * Wires the outbox for any service that sets {@code platform.outbox.topic}. Topics are
 * provisioned explicitly (broker auto-create is off platform-wide) and the backlog
 * gauge is registered here so every service gets the same alertable metric for free.
 */
@AutoConfiguration
@EnableConfigurationProperties(OutboxProperties.class)
@ConditionalOnProperty(prefix = "platform.outbox", name = "topic")
public class OutboxAutoConfiguration {

    @Bean
    public OutboxAppender outboxAppender(OutboxRepository repository, ObjectMapper objectMapper,
                                         ObjectProvider<Tracer> tracerProvider, Clock clock) {
        return new OutboxAppender(repository, objectMapper, tracerProvider, clock);
    }

    @Bean
    public OutboxRelay outboxRelay(OutboxRepository repository,
                                   KafkaTemplate<String, String> kafkaTemplate,
                                   OutboxProperties properties, Clock clock,
                                   MeterRegistry meterRegistry) {
        Gauge.builder("platform_outbox_backlog", repository,
                        OutboxRepository::countByPublishedAtIsNullAndDeadLetteredFalse)
                .description("Outbox rows awaiting publication")
                .register(meterRegistry);
        return new OutboxRelay(repository, kafkaTemplate, properties, clock);
    }

    @Bean
    public NewTopic outboxTopic(OutboxProperties properties) {
        return TopicBuilder.name(properties.topic()).partitions(3).replicas(1).build();
    }

    @Bean
    public NewTopic outboxDlqTopic(OutboxProperties properties) {
        return TopicBuilder.name(properties.dlqTopic()).partitions(1).replicas(1).build();
    }
}
