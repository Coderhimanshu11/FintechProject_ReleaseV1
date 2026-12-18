package com.fintech.platform.notification.application.port.in;

import com.fintech.platform.notification.domain.model.NotificationCategory;
import com.fintech.platform.notification.domain.model.NotificationChannel;
import com.fintech.platform.notification.domain.model.NotificationStatus;

import java.time.Instant;
import java.util.UUID;

/**
 * A notification as the application layer sees it.
 *
 * <p>Carries the rendered subject but never the body — the body is PII and only its hash
 * is retained (design §13). Anything that wants the text must re-render from the stored
 * template version.
 */
public record NotificationView(UUID id, UUID eventId, UUID recipientId,
                               NotificationChannel channel, NotificationCategory category,
                               String templateKey, int templateVersion, NotificationStatus status,
                               int attempts, Instant nextAttemptAt, String renderedSubject,
                               String bodyHash, String failureReason, String suppressionReason,
                               String providerMessageId, Instant createdAt, Instant sentAt,
                               Instant readAt) {
}
