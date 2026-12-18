package com.fintech.platform.notification.application.service;

import com.fintech.platform.notification.application.port.in.NotificationView;
import com.fintech.platform.notification.application.port.out.DeliveryProviderPort;
import com.fintech.platform.notification.application.port.out.DeliveryProviderPort.DeliveryRequest;
import com.fintech.platform.notification.application.port.out.DeliveryProviderPort.DeliveryResult;
import com.fintech.platform.notification.application.port.out.NotificationStorePort;
import com.fintech.platform.notification.domain.model.NotificationCategory;
import com.fintech.platform.notification.domain.model.NotificationChannel;
import com.fintech.platform.notification.domain.service.RetrySchedule;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Delivers pending notifications and applies the retry policy.
 *
 * <p>Ordering inside {@link #dispatch} is the safety argument: the provider message id is
 * recorded <em>before</em> the send call. If the process dies mid-send, the row shows an
 * attempt was in flight, which is reconcilable — whereas sending first and recording
 * after leaves an unanswerable "did that go out?" and a strong temptation to resend.
 *
 * <p>A provider <em>rejection</em> (4xx: invalid address, hard bounce) is terminal and
 * never retried; an <em>outage</em> (5xx, timeout, open circuit) is retried on a long
 * backoff. Conflating the two either burns quota on addresses that will never work or
 * abandons messages on a blip.
 */
@Service
public class NotificationDispatcher {

    private static final Logger log = LoggerFactory.getLogger(NotificationDispatcher.class);

    private final NotificationStorePort store;
    private final Map<NotificationChannel, DeliveryProviderPort> providers =
            new EnumMap<>(NotificationChannel.class);
    private final Clock clock;
    private final MeterRegistry meterRegistry;
    private final Timer deliveryLatency;

    public NotificationDispatcher(NotificationStorePort store,
                                  List<DeliveryProviderPort> deliveryProviders, Clock clock,
                                  MeterRegistry meterRegistry) {
        this.store = store;
        this.clock = clock;
        this.meterRegistry = meterRegistry;
        for (DeliveryProviderPort provider : deliveryProviders) {
            this.providers.put(provider.channel(), provider);
        }
        this.deliveryLatency = Timer.builder("notification_delivery_latency")
                .description("Time from notification creation to provider acceptance")
                .publishPercentileHistogram()
                .minimumExpectedValue(Duration.ofMillis(50))
                .maximumExpectedValue(Duration.ofMinutes(10))
                .register(meterRegistry);
    }

    /** Drives one notification as far as it can go. Safe to call repeatedly. */
    public void dispatch(NotificationView notification) {
        if (notification.status().isTerminal()) {
            return;
        }
        DeliveryProviderPort provider = providers.get(notification.channel());
        if (provider == null) {
            // A channel with no configured provider is a deployment gap, not a message
            // fault. Fail it permanently so it surfaces rather than looping forever.
            fail(notification, "NO_PROVIDER_FOR_CHANNEL", false);
            return;
        }

        Optional<String> body = store.findPendingBody(notification.id());
        if (body.isEmpty()) {
            // The body is cleared on success, so an empty one here means this row was
            // already delivered by a concurrent sweep. Nothing to do.
            log.debug("Notification {} has no pending body; already delivered", notification.id());
            return;
        }

        String providerMessageId = "notification-" + notification.id();
        // Written BEFORE the send. See the class comment.
        store.markDispatching(notification.id(), providerMessageId, clock.instant());

        DeliveryResult result = provider.send(new DeliveryRequest(notification.id(),
                notification.recipientId(), notification.renderedSubject(), body.get()));

        if (result.accepted()) {
            store.markSent(notification.id(), clock.instant());
            meterRegistry.counter("notification_sent_total",
                    "channel", notification.channel().name()).increment();
            deliveryLatency.record(Duration.between(notification.createdAt(), clock.instant()));
            log.info("Notification {} sent via {}", notification.id(), notification.channel());
            return;
        }

        fail(notification, result.failureReason(), result.rejectedByProvider());
    }

    private void fail(NotificationView notification, String reason, boolean rejectedByProvider) {
        int attempts = notification.attempts() + 1;
        boolean retryable = RetrySchedule.isRetryable(rejectedByProvider)
                && RetrySchedule.hasAttemptsRemaining(attempts);

        Instant nextAttempt = retryable
                ? RetrySchedule.nextAttemptAt(attempts, clock.instant())
                : null;

        store.markFailed(notification.id(), reason, nextAttempt, clock.instant());
        meterRegistry.counter("notification_failed_total",
                "channel", notification.channel().name(),
                "reason", rejectedByProvider ? "rejected" : "unavailable").increment();

        if (nextAttempt == null) {
            // A security notice that never arrived is a security control that silently
            // stopped working, so it is logged at a level that pages (design §15).
            if (notification.category() == NotificationCategory.SECURITY) {
                log.error("SECURITY notification {} permanently failed for recipient {}: {}",
                        notification.id(), notification.recipientId(), reason);
            } else {
                log.warn("Notification {} permanently failed after {} attempts: {}",
                        notification.id(), attempts, reason);
            }
        } else {
            log.info("Notification {} attempt {} failed ({}), retrying at {}",
                    notification.id(), attempts, reason, nextAttempt);
        }
    }

    /** Records a provider delivery receipt. Separate from acceptance — see §8 F2. */
    public void recordDelivered(UUID notificationId) {
        store.markDelivered(notificationId, clock.instant());
    }
}
