package com.fintech.platform.notification.application.service;

import com.fintech.platform.commons.id.Uuids;
import com.fintech.platform.notification.application.port.in.NotificationView;
import com.fintech.platform.notification.application.port.out.NotificationStorePort;
import com.fintech.platform.notification.application.port.out.NotificationStorePort.NewNotification;
import com.fintech.platform.notification.application.port.out.NotificationStorePort.RecipientPreference;
import com.fintech.platform.notification.application.port.out.NotificationStorePort.TemplateRecord;
import com.fintech.platform.notification.domain.exception.TemplateRenderException;
import com.fintech.platform.notification.domain.model.NotificationChannel;
import com.fintech.platform.notification.domain.model.NotificationStatus;
import com.fintech.platform.notification.domain.model.SuppressionDecision;
import com.fintech.platform.notification.domain.service.SuppressionPolicy;
import com.fintech.platform.notification.domain.service.TemplateRenderer;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.HexFormat;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Turns a domain event into a persisted intent to notify.
 *
 * <p>Creating the row is the idempotent step: the {@code (event_id, channel, recipient_id)}
 * unique constraint means a redelivered event produces no second message. Everything
 * after this — dispatch, retries, receipts — operates on a row that is guaranteed unique.
 *
 * <p>Suppression is decided <em>before</em> dispatch but still recorded: "we deliberately
 * did not tell the customer" is an auditable decision, not an absence of a record.
 */
@Service
public class NotificationFactory {

    private static final Logger log = LoggerFactory.getLogger(NotificationFactory.class);
    private static final String DEFAULT_LOCALE = "en";

    private final NotificationStorePort store;
    private final Clock clock;
    private final MeterRegistry meterRegistry;

    public NotificationFactory(NotificationStorePort store, Clock clock,
                               MeterRegistry meterRegistry) {
        this.store = store;
        this.clock = clock;
        this.meterRegistry = meterRegistry;
    }

    /**
     * @return the created notification, or empty when it was a duplicate or no template
     *         exists for this event/channel
     */
    public Optional<NotificationView> createFor(UUID eventId, UUID recipientId,
                                                NotificationChannel channel, String templateKey,
                                                Map<String, String> values) {
        Optional<TemplateRecord> maybeTemplate =
                store.findActiveTemplate(templateKey, channel, DEFAULT_LOCALE);
        if (maybeTemplate.isEmpty()) {
            // Not an error: not every event has a template on every channel, and the set
            // grows over time. Dead-lettering here would page on-call for a feature gap.
            log.debug("No active template {} for channel {}", templateKey, channel);
            return Optional.empty();
        }
        TemplateRecord template = maybeTemplate.get();

        String subject;
        String body;
        try {
            subject = template.subject() == null ? null
                    : TemplateRenderer.render(template.subject(), values);
            body = TemplateRenderer.render(template.body(), values);
        } catch (TemplateRenderException e) {
            // One notification fails, never the batch. A template shipped referencing a
            // field the event does not carry must not stall the partition.
            meterRegistry.counter("template_render_failures_total", "template", templateKey)
                    .increment();
            log.error("Template {} v{} failed to render for event {}: {}",
                    templateKey, template.version(), eventId, e.getMessage());
            return Optional.empty();
        }

        Instant now = clock.instant();
        SuppressionDecision decision = decide(recipientId, channel, template, now);

        NotificationStatus status = switch (decision.outcome()) {
            case SEND, DEFER -> NotificationStatus.PENDING;
            case SUPPRESS -> NotificationStatus.SUPPRESSED;
        };
        Instant nextAttempt = switch (decision.outcome()) {
            case SEND -> now;
            case DEFER -> deferUntil(recipientId, channel, template, now);
            case SUPPRESS -> null;
        };

        Optional<NotificationView> created = store.create(new NewNotification(
                Uuids.v7(), eventId, recipientId, channel, template.category(),
                template.templateKey(), template.version(), status, subject,
                // The body is stored only because a retry needs something to resend; it
                // is cleared the moment delivery succeeds or the message is suppressed.
                status == NotificationStatus.SUPPRESSED ? null : body,
                hash(body), nextAttempt));

        if (created.isEmpty()) {
            // The constraint refused it: this event was already turned into a message.
            // Expected under at-least-once delivery, and precisely the outcome we want.
            meterRegistry.counter("notification_duplicate_total").increment();
            log.debug("Duplicate suppressed for event {} channel {}", eventId, channel);
            return Optional.empty();
        }

        meterRegistry.counter("notification_enqueued_total",
                "channel", channel.name(), "category", template.category().name()).increment();
        if (status == NotificationStatus.SUPPRESSED) {
            meterRegistry.counter("notification_suppressed_total",
                    "reason", decision.reason()).increment();
        }
        return created;
    }

    private SuppressionDecision decide(UUID recipientId, NotificationChannel channel,
                                       TemplateRecord template, Instant now) {
        Optional<RecipientPreference> preference =
                store.findPreference(recipientId, channel, template.category());
        // Absent preference means default-on. Defaulting to off would silently stop
        // transactional notices for every customer who never opened the settings page.
        return SuppressionPolicy.evaluate(
                template.category(),
                preference.map(RecipientPreference::enabled).orElse(true),
                preference.map(RecipientPreference::quietHoursStart).orElse(null),
                preference.map(RecipientPreference::quietHoursEnd).orElse(null),
                preference.map(RecipientPreference::timezone).orElse(ZoneId.of("UTC")),
                now);
    }

    private Instant deferUntil(UUID recipientId, NotificationChannel channel,
                               TemplateRecord template, Instant now) {
        Optional<RecipientPreference> preference =
                store.findPreference(recipientId, channel, template.category());
        return SuppressionPolicy.nextSendableAt(
                preference.map(RecipientPreference::quietHoursEnd).orElse(null),
                preference.map(RecipientPreference::timezone).orElse(ZoneId.of("UTC")),
                now);
    }

    /**
     * SHA-256 of the rendered body. Auditors need proof of what was sent; the hash plus
     * the stored template version provides it without retaining the PII itself.
     */
    static String hash(String body) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(body.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is required by the JDK spec", e);
        }
    }
}
