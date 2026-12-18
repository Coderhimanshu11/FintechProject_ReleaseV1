package com.fintech.platform.notification.adapter.out.delivery;

import com.fintech.platform.notification.application.port.out.DeliveryProviderPort;
import com.fintech.platform.notification.domain.model.NotificationChannel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Component;

/**
 * In-app delivery: the row already exists in the database, so "delivery" is just pushing
 * it to any connected WebSocket session.
 *
 * <p>This adapter <strong>always reports acceptance</strong>, including when nobody is
 * connected — and that is correct rather than lazy. The database is the system of record
 * for in-app notifications; a customer with a closed browser has lost nothing and will
 * see it in their inbox. Reporting failure would retry forever for every offline user
 * and eventually mark real notifications permanently failed.
 */
@Component
class InAppDeliveryAdapter implements DeliveryProviderPort {

    private static final Logger log = LoggerFactory.getLogger(InAppDeliveryAdapter.class);

    private final SimpMessagingTemplate messaging;

    InAppDeliveryAdapter(SimpMessagingTemplate messaging) {
        this.messaging = messaging;
    }

    @Override
    public NotificationChannel channel() {
        return NotificationChannel.IN_APP;
    }

    @Override
    public DeliveryResult send(DeliveryRequest request) {
        try {
            // Per-user destination: a customer must never receive another's notification.
            messaging.convertAndSendToUser(request.recipientId().toString(),
                    "/queue/notifications",
                    new InAppMessage(request.notificationId().toString(), request.subject(),
                            request.body()));
        } catch (RuntimeException e) {
            // A broker hiccup must not fail the notification: the inbox read path does
            // not depend on this push having succeeded.
            log.debug("WebSocket push failed for {}; the inbox copy is authoritative",
                    request.notificationId());
        }
        return DeliveryResult.accepted("in-app-" + request.notificationId());
    }

    record InAppMessage(String id, String subject, String body) {
    }
}
