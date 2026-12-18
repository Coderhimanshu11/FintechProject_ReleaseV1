package org.example.fintech.event;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.example.fintech.model.enums.NotificationType;
import org.example.fintech.service.NotificationService;

@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "app.kafka.enabled", havingValue = "true")
public class TransactionEventListener {

    private final NotificationService notificationService;

    @KafkaListener(topics = "${app.kafka.topic}", groupId = "notification-service")
    public void onTransactionEvent(TransactionEvent event) {
        log.info("transaction event received ref={} type={} amount={} {}", event.reference(), event.type(), event.amount(), event.currency());
        switch (event.type()) {
            case "DEPOSIT" -> notify(event.destinationUserId(), "Deposit received",
                    amountText(event) + " deposited into " + event.destinationAccountNumber());
            case "WITHDRAWAL" -> notify(event.sourceUserId(), "Withdrawal completed",
                    amountText(event) + " withdrawn from " + event.sourceAccountNumber());
            case "TRANSFER" -> {
                notify(event.sourceUserId(), "Transfer sent",
                        amountText(event) + " sent to " + event.destinationAccountNumber());
                notify(event.destinationUserId(), "Transfer received",
                        amountText(event) + " received from " + event.sourceAccountNumber());
            }
            default -> log.warn("ignoring unknown transaction event type={} ref={}", event.type(), event.reference());
        }
    }

    private void notify(Long userId, String title, String message) {
        if (userId == null || userId == 1L) {
            return; // no notifications for the system account
        }
        notificationService.deliver(userId, NotificationType.TRANSACTION, title, message);
    }

    private String amountText(TransactionEvent event) {
        return event.amount().toPlainString() + " " + event.currency();
    }
}
