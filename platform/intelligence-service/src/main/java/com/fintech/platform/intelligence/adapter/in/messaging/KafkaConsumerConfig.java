package com.fintech.platform.intelligence.adapter.in.messaging;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.ExponentialBackOff;

/**
 * Adds a bounded retry then DLQ to the listener container: a poison message must never
 * block its partition forever, and a transient failure must not drop an event. Offsets
 * commit only after the handler returns, so a crash mid-handler redelivers — which the
 * idempotency claim makes safe.
 *
 * <p>The {@link ConsumerFactory} is deliberately injected rather than built here: Boot's
 * auto-configured factory is what {@code @ServiceConnection} and any environment
 * override actually reach, so constructing our own would silently ignore them.
 */
@Configuration
class KafkaConsumerConfig {

    @Bean
    ConcurrentKafkaListenerContainerFactory<String, String> kafkaListenerContainerFactory(
            ConsumerFactory<String, String> consumerFactory,
            KafkaTemplate<String, String> kafkaTemplate) {
        ConcurrentKafkaListenerContainerFactory<String, String> factory =
                new ConcurrentKafkaListenerContainerFactory<>();
        factory.setConsumerFactory(consumerFactory);

        ExponentialBackOff backOff = new ExponentialBackOff(500L, 2.0);
        backOff.setMaxAttempts(3);
        factory.setCommonErrorHandler(new DefaultErrorHandler(
                new DeadLetterPublishingRecoverer(kafkaTemplate), backOff));
        return factory;
    }
}
