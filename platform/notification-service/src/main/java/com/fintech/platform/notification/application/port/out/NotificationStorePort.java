package com.fintech.platform.notification.application.port.out;

import com.fintech.platform.notification.application.port.in.NotificationView;
import com.fintech.platform.notification.domain.model.NotificationCategory;
import com.fintech.platform.notification.domain.model.NotificationChannel;
import com.fintech.platform.notification.domain.model.NotificationStatus;

import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Persistence port.
 *
 * <p>{@link #create} is the idempotent step: the row <em>is</em> the intent to send, and
 * the {@code (event_id, channel, recipient_id)} unique constraint is what guarantees a
 * customer receives one message rather than one per redelivery. Everything downstream
 * assumes that guarantee holds.
 */
public interface NotificationStorePort {

    /**
     * @return empty when a notification for this (event, channel, recipient) already
     *         exists — a duplicate, which is expected under at-least-once delivery and
     *         is not an error
     */
    Optional<NotificationView> create(NewNotification notification);

    Optional<NotificationView> findById(UUID notificationId);

    List<NotificationView> inbox(UUID recipientId, int limit);

    /** Rows whose backoff has elapsed, claimed oldest-first. */
    List<NotificationView> findDue(Instant now, int limit);

    /** The rendered body, present only while delivery is still outstanding. */
    Optional<String> findPendingBody(UUID notificationId);

    /**
     * Records the provider's id <em>before</em> dispatch, so a crash between send and
     * status update leaves evidence to reconcile against rather than an unanswerable
     * "did it go out?" (design §10).
     */
    boolean markDispatching(UUID notificationId, String providerMessageId, Instant now);

    boolean markSent(UUID notificationId, Instant sentAt);

    boolean markDelivered(UUID notificationId, Instant deliveredAt);

    /** @param nextAttemptAt null when the retry schedule is exhausted */
    boolean markFailed(UUID notificationId, String reason, Instant nextAttemptAt, Instant now);

    boolean markSuppressed(UUID notificationId, String reason, Instant now);

    boolean markRead(UUID notificationId, UUID recipientId, Instant readAt);

    /** Operator redrive: FAILED back to PENDING with the attempt counter reset. */
    boolean redrive(UUID notificationId, Instant now);

    long countByStatus(NotificationStatus status);

    // --- preferences -------------------------------------------------------------------

    Optional<RecipientPreference> findPreference(UUID customerId, NotificationChannel channel,
                                                 NotificationCategory category);

    void upsertPreference(RecipientPreference preference);

    // --- templates ---------------------------------------------------------------------

    Optional<TemplateRecord> findActiveTemplate(String templateKey, NotificationChannel channel,
                                                String locale);

    record NewNotification(UUID id, UUID eventId, UUID recipientId, NotificationChannel channel,
                           NotificationCategory category, String templateKey, int templateVersion,
                           NotificationStatus status, String renderedSubject, String body,
                           String bodyHash, Instant nextAttemptAt) {
    }

    record RecipientPreference(UUID customerId, NotificationChannel channel,
                               NotificationCategory category, boolean enabled,
                               Integer quietHoursStart, Integer quietHoursEnd, ZoneId timezone) {
    }

    record TemplateRecord(String templateKey, int version, NotificationChannel channel,
                          String locale, String subject, String body,
                          NotificationCategory category) {
    }

    record OutboxEvent(String aggregateId, String eventType, int eventVersion, Object payload) {
    }
}
