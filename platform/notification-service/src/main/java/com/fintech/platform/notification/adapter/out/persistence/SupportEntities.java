package com.fintech.platform.notification.adapter.out.persistence;

import com.fintech.platform.notification.application.port.out.NotificationStorePort.RecipientPreference;
import com.fintech.platform.notification.application.port.out.NotificationStorePort.TemplateRecord;
import com.fintech.platform.notification.domain.model.NotificationCategory;
import com.fintech.platform.notification.domain.model.NotificationChannel;
import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.io.Serializable;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Objects;
import java.util.UUID;

@Embeddable
class PreferenceId implements Serializable {

    @Column(name = "customer_id")
    private UUID customerId;

    @Enumerated(EnumType.STRING)
    @Column(name = "channel", length = 16)
    private NotificationChannel channel;

    @Enumerated(EnumType.STRING)
    @Column(name = "category", length = 24)
    private NotificationCategory category;

    protected PreferenceId() {
    }

    PreferenceId(UUID customerId, NotificationChannel channel, NotificationCategory category) {
        this.customerId = customerId;
        this.channel = channel;
        this.category = category;
    }

    UUID customerId() {
        return customerId;
    }

    NotificationChannel channel() {
        return channel;
    }

    NotificationCategory category() {
        return category;
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof PreferenceId that)) {
            return false;
        }
        return Objects.equals(customerId, that.customerId) && channel == that.channel
                && category == that.category;
    }

    @Override
    public int hashCode() {
        return Objects.hash(customerId, channel, category);
    }
}

@Entity
@Table(name = "preferences")
class PreferenceEntity {

    @EmbeddedId
    private PreferenceId id;

    @Column(nullable = false)
    private boolean enabled;

    @Column(name = "quiet_hours_start")
    private Short quietHoursStart;

    @Column(name = "quiet_hours_end")
    private Short quietHoursEnd;

    @Column(nullable = false, length = 64)
    private String timezone;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected PreferenceEntity() {
    }

    PreferenceEntity(PreferenceId id, boolean enabled, Short quietHoursStart, Short quietHoursEnd,
                     String timezone, Instant updatedAt) {
        this.id = id;
        this.enabled = enabled;
        this.quietHoursStart = quietHoursStart;
        this.quietHoursEnd = quietHoursEnd;
        this.timezone = timezone;
        this.updatedAt = updatedAt;
    }

    void apply(boolean enabled, Short start, Short end, String timezone, Instant now) {
        this.enabled = enabled;
        this.quietHoursStart = start;
        this.quietHoursEnd = end;
        this.timezone = timezone;
        this.updatedAt = now;
    }

    RecipientPreference toRecord() {
        return new RecipientPreference(id.customerId(), id.channel(), id.category(), enabled,
                quietHoursStart == null ? null : quietHoursStart.intValue(),
                quietHoursEnd == null ? null : quietHoursEnd.intValue(),
                ZoneId.of(timezone));
    }
}

@Entity
@Table(name = "templates")
class TemplateEntity {

    @Embeddable
    static class Key implements Serializable {

        @Column(name = "template_key", length = 64)
        private String templateKey;

        @Column(name = "version")
        private int version;

        @Enumerated(EnumType.STRING)
        @Column(name = "channel", length = 16)
        private NotificationChannel channel;

        @Column(name = "locale", length = 8)
        private String locale;

        protected Key() {
        }

        @Override
        public boolean equals(Object other) {
            if (this == other) {
                return true;
            }
            if (!(other instanceof Key that)) {
                return false;
            }
            return version == that.version && Objects.equals(templateKey, that.templateKey)
                    && channel == that.channel && Objects.equals(locale, that.locale);
        }

        @Override
        public int hashCode() {
            return Objects.hash(templateKey, version, channel, locale);
        }
    }

    @EmbeddedId
    private Key id;

    @Column(length = 255)
    private String subject;

    @Column(nullable = false)
    private String body;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 24)
    private NotificationCategory category;

    @Column(nullable = false)
    private boolean active;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected TemplateEntity() {
    }

    TemplateRecord toRecord() {
        return new TemplateRecord(id.templateKey, id.version, id.channel, id.locale, subject,
                body, category);
    }
}

@Entity
@Table(name = "processed_events")
class ProcessedEventEntity {

    @Id
    @Column(name = "event_id")
    private UUID eventId;

    @Column(nullable = false, length = 64)
    private String consumer;

    @Column(name = "processed_at", nullable = false)
    private Instant processedAt;

    protected ProcessedEventEntity() {
    }

    ProcessedEventEntity(UUID eventId, String consumer, Instant processedAt) {
        this.eventId = eventId;
        this.consumer = consumer;
        this.processedAt = processedAt;
    }
}
