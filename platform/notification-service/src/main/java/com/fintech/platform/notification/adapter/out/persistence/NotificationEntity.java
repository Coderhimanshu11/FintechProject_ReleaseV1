package com.fintech.platform.notification.adapter.out.persistence;

import com.fintech.platform.notification.application.port.in.NotificationView;
import com.fintech.platform.notification.domain.model.NotificationCategory;
import com.fintech.platform.notification.domain.model.NotificationChannel;
import com.fintech.platform.notification.domain.model.NotificationStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;
import java.util.UUID;

/**
 * One intended message.
 *
 * <p>{@code toString} is overridden to exclude the body and subject. The single
 * highest-risk log line in this service is a well-meaning
 * {@code log.debug("sending {}", entity)}, and the entity itself is the last place that
 * can stop it.
 */
@Entity
@Table(name = "notifications")
class NotificationEntity {

    @Id
    private UUID id;

    @Column(name = "event_id", nullable = false, updatable = false)
    private UUID eventId;

    @Column(name = "recipient_id", nullable = false, updatable = false)
    private UUID recipientId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false, length = 16)
    private NotificationChannel channel;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false, length = 24)
    private NotificationCategory category;

    @Column(name = "template_key", nullable = false, updatable = false, length = 64)
    private String templateKey;

    @Column(name = "template_version", nullable = false, updatable = false)
    private int templateVersion;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private NotificationStatus status;

    @Column(nullable = false)
    private int attempts;

    @Column(name = "next_attempt_at")
    private Instant nextAttemptAt;

    @Column(name = "provider_message_id", length = 128)
    private String providerMessageId;

    @Column(name = "failure_reason", length = 255)
    private String failureReason;

    @Column(name = "suppression_reason", length = 64)
    private String suppressionReason;

    @Column(name = "rendered_subject", length = 255)
    private String renderedSubject;

    /** Cleared on terminal success so the PII does not outlive the delivery. */
    @Column(name = "body")
    private String body;

    @Column(name = "body_hash", nullable = false, updatable = false, length = 64)
    private String bodyHash;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Column(name = "sent_at")
    private Instant sentAt;

    @Column(name = "read_at")
    private Instant readAt;

    @Version
    @Column(name = "version")
    private long version;

    protected NotificationEntity() {
        // JPA
    }

    NotificationEntity(UUID id, UUID eventId, UUID recipientId, NotificationChannel channel,
                       NotificationCategory category, String templateKey, int templateVersion,
                       NotificationStatus status, String renderedSubject, String body,
                       String bodyHash, Instant nextAttemptAt, Instant now) {
        this.id = id;
        this.eventId = eventId;
        this.recipientId = recipientId;
        this.channel = channel;
        this.category = category;
        this.templateKey = templateKey;
        this.templateVersion = templateVersion;
        this.status = status;
        this.attempts = 0;
        this.renderedSubject = renderedSubject;
        this.body = body;
        this.bodyHash = bodyHash;
        this.nextAttemptAt = nextAttemptAt;
        this.createdAt = now;
        this.updatedAt = now;
    }

    String body() {
        return body;
    }

    NotificationView toView() {
        return new NotificationView(id, eventId, recipientId, channel, category, templateKey,
                templateVersion, status, attempts, nextAttemptAt, renderedSubject, bodyHash,
                failureReason, suppressionReason, providerMessageId, createdAt, sentAt, readAt);
    }

    @Override
    public String toString() {
        // Never the body, never the subject, never the recipient's address.
        return "NotificationEntity[id=" + id + ", channel=" + channel
                + ", category=" + category + ", status=" + status + "]";
    }
}
