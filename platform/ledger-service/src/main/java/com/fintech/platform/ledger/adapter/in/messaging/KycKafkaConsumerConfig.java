package com.fintech.platform.ledger.adapter.in.messaging;

import org.apache.kafka.common.TopicPartition;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.CommonErrorHandler;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.FixedBackOff;

@Configuration
public class KycKafkaConsumerConfig {

    @Bean
    public CommonErrorHandler kycKafkaErrorHandler(
            KafkaTemplate<Object, Object> kafkaTemplate,
            @Value("${ledger.provisioning.dlq-topic}") String dlqTopic) {

        DeadLetterPublishingRecoverer recoverer =
                new DeadLetterPublishingRecoverer(
                        kafkaTemplate,
                        (record, exception) ->
                                new TopicPartition(dlqTopic, -1)
                );

        // Initial attempt + 3 retries, with a 1-second delay.
        return new DefaultErrorHandler(
                recoverer,
                new FixedBackOff(1000L, 3L)
        );
    }
}