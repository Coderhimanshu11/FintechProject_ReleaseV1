package com.fintech.platform.notification.application.port.out;

import com.fintech.platform.notification.domain.model.NotificationChannel;

import java.util.UUID;

/**
 * One outbound channel — email, SMS, push, or in-app.
 *
 * <p>The result distinguishes a <em>rejection</em> from an <em>outage</em>, and the whole
 * retry policy hinges on it: a rejected address is an answer and must never be retried,
 * while an outage is unknown and must be. Collapsing them into a boolean would either
 * burn quota retrying invalid addresses forever or abandon messages on a transient blip.
 */
public interface DeliveryProviderPort {

    NotificationChannel channel();

    DeliveryResult send(DeliveryRequest request);

    record DeliveryRequest(UUID notificationId, UUID recipientId, String subject, String body) {
    }

    record DeliveryResult(boolean accepted, String providerMessageId, boolean rejectedByProvider,
                          String failureReason) {

        public static DeliveryResult accepted(String providerMessageId) {
            return new DeliveryResult(true, providerMessageId, false, null);
        }

        /** A 4xx: invalid address, hard bounce, blocked recipient. Terminal. */
        public static DeliveryResult rejected(String reason) {
            return new DeliveryResult(false, null, true, reason);
        }

        /** A 5xx, timeout, or open circuit. Outcome unknown; retry. */
        public static DeliveryResult unavailable(String reason) {
            return new DeliveryResult(false, null, false, reason);
        }
    }
}
