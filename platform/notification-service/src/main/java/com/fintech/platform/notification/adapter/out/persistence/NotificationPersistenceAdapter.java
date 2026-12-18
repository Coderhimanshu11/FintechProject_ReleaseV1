package com.fintech.platform.notification.adapter.out.persistence;

import com.fintech.platform.notification.application.port.in.NotificationView;
import com.fintech.platform.notification.application.port.out.NotificationStorePort;
import com.fintech.platform.notification.application.port.out.ProcessedEventPort;
import com.fintech.platform.notification.domain.model.NotificationCategory;
import com.fintech.platform.notification.domain.model.NotificationChannel;
import com.fintech.platform.notification.domain.model.NotificationStatus;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

interface NotificationJpaRepository extends JpaRepository<NotificationEntity, UUID> {

    List<NotificationEntity> findByRecipientIdOrderByCreatedAtDesc(UUID recipientId,
                                                                  Pageable pageable);

    /**
     * Due work: anything PENDING or FAILED whose backoff has elapsed. A null
     * next_attempt_at means the retry schedule is exhausted, so it is excluded.
     */
    @Query("""
            select n from NotificationEntity n
            where n.status in (:statuses) and n.nextAttemptAt is not null
              and n.nextAttemptAt <= :now
            order by n.nextAttemptAt asc
            """)
    List<NotificationEntity> findDue(@Param("statuses") List<NotificationStatus> statuses,
                                     @Param("now") Instant now, Pageable pageable);

    // Bulk updates bypass the persistence context; flush and clear keep a read-back in
    // the same transaction from seeing stale cached state.
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update NotificationEntity n
            set n.providerMessageId = :providerMessageId, n.attempts = n.attempts + 1,
                n.updatedAt = :now, n.version = n.version + 1
            where n.id = :id and n.status in (:sendable)
            """)
    int markDispatching(@Param("id") UUID id, @Param("providerMessageId") String providerMessageId,
                        @Param("now") Instant now,
                        @Param("sendable") List<NotificationStatus> sendable);

    /** Clears the body: the PII must not outlive a successful delivery. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update NotificationEntity n
            set n.status = :sent, n.sentAt = :sentAt, n.updatedAt = :sentAt,
                n.nextAttemptAt = null, n.body = null, n.failureReason = null,
                n.version = n.version + 1
            where n.id = :id and n.status in (:sendable)
            """)
    int markSent(@Param("id") UUID id, @Param("sent") NotificationStatus sent,
                 @Param("sentAt") Instant sentAt,
                 @Param("sendable") List<NotificationStatus> sendable);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update NotificationEntity n
            set n.status = :delivered, n.updatedAt = :now, n.version = n.version + 1
            where n.id = :id and n.status = :sent
            """)
    int markDelivered(@Param("id") UUID id, @Param("delivered") NotificationStatus delivered,
                      @Param("sent") NotificationStatus sent, @Param("now") Instant now);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update NotificationEntity n
            set n.status = :failed, n.failureReason = :reason, n.nextAttemptAt = :nextAttemptAt,
                n.updatedAt = :now, n.version = n.version + 1
            where n.id = :id and n.status not in (:terminal)
            """)
    int markFailed(@Param("id") UUID id, @Param("failed") NotificationStatus failed,
                   @Param("reason") String reason,
                   @Param("nextAttemptAt") Instant nextAttemptAt, @Param("now") Instant now,
                   @Param("terminal") List<NotificationStatus> terminal);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update NotificationEntity n
            set n.status = :suppressed, n.suppressionReason = :reason, n.nextAttemptAt = null,
                n.body = null, n.updatedAt = :now, n.version = n.version + 1
            where n.id = :id and n.status = :pending
            """)
    int markSuppressed(@Param("id") UUID id, @Param("suppressed") NotificationStatus suppressed,
                       @Param("pending") NotificationStatus pending,
                       @Param("reason") String reason, @Param("now") Instant now);

    /** Ownership is in the WHERE clause, not checked afterwards — an IDOR guard. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update NotificationEntity n
            set n.readAt = :readAt, n.updatedAt = :readAt, n.version = n.version + 1
            where n.id = :id and n.recipientId = :recipientId and n.readAt is null
            """)
    int markRead(@Param("id") UUID id, @Param("recipientId") UUID recipientId,
                 @Param("readAt") Instant readAt);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update NotificationEntity n
            set n.status = :pending, n.attempts = 0, n.nextAttemptAt = :now,
                n.failureReason = null, n.updatedAt = :now, n.version = n.version + 1
            where n.id = :id and n.status = :failed
            """)
    int redrive(@Param("id") UUID id, @Param("pending") NotificationStatus pending,
                @Param("failed") NotificationStatus failed, @Param("now") Instant now);

    long countByStatus(NotificationStatus status);

    /**
     * Idempotent insert without exceptions.
     *
     * <p>{@code ON CONFLICT DO NOTHING} returns 0 rows on a duplicate instead of throwing.
     * The obvious alternative — insert, catch {@code DataIntegrityViolationException} —
     * does not work here: by the time the exception is caught, the repository boundary has
     * already flagged the transaction rollback-only and Postgres has aborted it, so the
     * commit fails with {@code UnexpectedRollbackException}. Even {@code REQUIRES_NEW}
     * only moves which transaction dies. Letting the database answer "already exists"
     * without raising is the only version that composes.
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = """
            insert into notifications (id, event_id, recipient_id, channel, category,
                                       template_key, template_version, status, attempts,
                                       next_attempt_at, rendered_subject, body, body_hash,
                                       created_at, updated_at, version)
            values (:id, :eventId, :recipientId, :channel, :category, :templateKey,
                    :templateVersion, :status, 0, :nextAttemptAt, :subject, :body,
                    :bodyHash, :now, :now, 0)
            on conflict (event_id, channel, recipient_id) do nothing
            """, nativeQuery = true)
    int insertIfAbsent(@Param("id") UUID id, @Param("eventId") UUID eventId,
                       @Param("recipientId") UUID recipientId, @Param("channel") String channel,
                       @Param("category") String category, @Param("templateKey") String templateKey,
                       @Param("templateVersion") int templateVersion,
                       @Param("status") String status,
                       @Param("nextAttemptAt") Instant nextAttemptAt,
                       @Param("subject") String subject, @Param("body") String body,
                       @Param("bodyHash") String bodyHash, @Param("now") Instant now);
}

interface PreferenceJpaRepository extends JpaRepository<PreferenceEntity, PreferenceId> {
}

interface TemplateJpaRepository extends JpaRepository<TemplateEntity, TemplateEntity.Key> {

    @Query("""
            select t from TemplateEntity t
            where t.id.templateKey = :key and t.id.channel = :channel and t.id.locale = :locale
              and t.active = true
            """)
    Optional<TemplateEntity> findActive(@Param("key") String key,
                                        @Param("channel") NotificationChannel channel,
                                        @Param("locale") String locale);
}

interface ProcessedEventJpaRepository extends JpaRepository<ProcessedEventEntity, UUID> {
}

@Component
class NotificationPersistenceAdapter implements NotificationStorePort, ProcessedEventPort {

    private static final List<NotificationStatus> SENDABLE =
            List.of(NotificationStatus.PENDING, NotificationStatus.FAILED);
    private static final List<NotificationStatus> TERMINAL =
            List.of(NotificationStatus.DELIVERED, NotificationStatus.SUPPRESSED);

    private final NotificationJpaRepository notifications;
    private final PreferenceJpaRepository preferences;
    private final TemplateJpaRepository templates;
    private final ProcessedEventJpaRepository processedEvents;

    NotificationPersistenceAdapter(NotificationJpaRepository notifications,
                                   PreferenceJpaRepository preferences,
                                   TemplateJpaRepository templates,
                                   ProcessedEventJpaRepository processedEvents) {
        this.notifications = notifications;
        this.preferences = preferences;
        this.templates = templates;
        this.processedEvents = processedEvents;
    }

    /**
     * The idempotent step. Returns empty when this event has already produced a message
     * on this channel for this person — the expected outcome under at-least-once
     * delivery, not an error.
     */
    @Override
    @Transactional
    public Optional<NotificationView> create(NewNotification n) {
        int inserted = notifications.insertIfAbsent(n.id(), n.eventId(), n.recipientId(),
                n.channel().name(), n.category().name(), n.templateKey(), n.templateVersion(),
                n.status().name(), n.nextAttemptAt(), n.renderedSubject(), n.body(),
                n.bodyHash(), Instant.now());
        if (inserted == 0) {
            return Optional.empty();
        }
        return notifications.findById(n.id()).map(NotificationEntity::toView);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<NotificationView> findById(UUID notificationId) {
        return notifications.findById(notificationId).map(NotificationEntity::toView);
    }

    @Override
    @Transactional(readOnly = true)
    public List<NotificationView> inbox(UUID recipientId, int limit) {
        return notifications.findByRecipientIdOrderByCreatedAtDesc(recipientId,
                        PageRequest.of(0, limit)).stream()
                .map(NotificationEntity::toView)
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<NotificationView> findDue(Instant now, int limit) {
        return notifications.findDue(SENDABLE, now, PageRequest.of(0, limit)).stream()
                .map(NotificationEntity::toView)
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<String> findPendingBody(UUID notificationId) {
        return notifications.findById(notificationId)
                .map(NotificationEntity::body)
                .filter(body -> !body.isBlank());
    }

    @Override
    @Transactional
    public boolean markDispatching(UUID id, String providerMessageId, Instant now) {
        return notifications.markDispatching(id, providerMessageId, now, SENDABLE) == 1;
    }

    @Override
    @Transactional
    public boolean markSent(UUID id, Instant sentAt) {
        return notifications.markSent(id, NotificationStatus.SENT, sentAt, SENDABLE) == 1;
    }

    @Override
    @Transactional
    public boolean markDelivered(UUID id, Instant deliveredAt) {
        return notifications.markDelivered(id, NotificationStatus.DELIVERED,
                NotificationStatus.SENT, deliveredAt) == 1;
    }

    @Override
    @Transactional
    public boolean markFailed(UUID id, String reason, Instant nextAttemptAt, Instant now) {
        return notifications.markFailed(id, NotificationStatus.FAILED, truncate(reason),
                nextAttemptAt, now, TERMINAL) == 1;
    }

    @Override
    @Transactional
    public boolean markSuppressed(UUID id, String reason, Instant now) {
        return notifications.markSuppressed(id, NotificationStatus.SUPPRESSED,
                NotificationStatus.PENDING, reason, now) == 1;
    }

    @Override
    @Transactional
    public boolean markRead(UUID id, UUID recipientId, Instant readAt) {
        return notifications.markRead(id, recipientId, readAt) == 1;
    }

    @Override
    @Transactional
    public boolean redrive(UUID id, Instant now) {
        return notifications.redrive(id, NotificationStatus.PENDING, NotificationStatus.FAILED,
                now) == 1;
    }

    @Override
    @Transactional(readOnly = true)
    public long countByStatus(NotificationStatus status) {
        return notifications.countByStatus(status);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<RecipientPreference> findPreference(UUID customerId,
                                                        NotificationChannel channel,
                                                        NotificationCategory category) {
        return preferences.findById(new PreferenceId(customerId, channel, category))
                .map(PreferenceEntity::toRecord);
    }

    @Override
    @Transactional
    public void upsertPreference(RecipientPreference preference) {
        PreferenceId id = new PreferenceId(preference.customerId(), preference.channel(),
                preference.category());
        Short start = preference.quietHoursStart() == null ? null
                : preference.quietHoursStart().shortValue();
        Short end = preference.quietHoursEnd() == null ? null
                : preference.quietHoursEnd().shortValue();
        String zone = preference.timezone() == null ? "UTC" : preference.timezone().getId();

        preferences.findById(id).ifPresentOrElse(
                existing -> existing.apply(preference.enabled(), start, end, zone, Instant.now()),
                () -> preferences.save(new PreferenceEntity(id, preference.enabled(), start, end,
                        zone, Instant.now())));
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<TemplateRecord> findActiveTemplate(String templateKey,
                                                       NotificationChannel channel,
                                                       String locale) {
        return templates.findActive(templateKey, channel, locale).map(TemplateEntity::toRecord);
    }

    /**
     * REQUIRES_NEW so the claim commits independently of the handler's transaction —
     * the boundary is explicit rather than accidental.
     */
    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean claim(UUID eventId, String consumer, Instant now) {
        try {
            processedEvents.saveAndFlush(new ProcessedEventEntity(eventId, consumer, now));
            return true;
        } catch (DataIntegrityViolationException e) {
            return false;
        }
    }

    /** Provider errors can be arbitrarily long; the column is 255. */
    private static String truncate(String reason) {
        if (reason == null) {
            return null;
        }
        return reason.length() <= 255 ? reason : reason.substring(0, 255);
    }
}
