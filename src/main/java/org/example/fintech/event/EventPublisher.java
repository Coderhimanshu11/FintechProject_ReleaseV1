package org.example.fintech.event;

public interface EventPublisher {

    void publish(TransactionEvent event);
}
