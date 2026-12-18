package com.fintech.platform.payment.adapter.out.persistence;

import com.fintech.platform.outbox.OutboxAppender;
import com.fintech.platform.payment.application.port.in.PaymentQueries.PaymentPage;
import com.fintech.platform.payment.application.port.in.PaymentView;
import com.fintech.platform.payment.application.port.out.PaymentStorePort;
import com.fintech.platform.payment.domain.model.PaymentStatus;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Implements the saga's persistence contract. The event-recording methods compose the
 * status CAS and the outbox insert in ONE transaction — a payment cannot reach a
 * terminal state without its event durably queued.
 */
@Component
class PaymentPersistenceAdapter implements PaymentStorePort {

    private static final List<PaymentStatus> TERMINAL =
            List.of(PaymentStatus.COMPLETED, PaymentStatus.FAILED);
    private static final List<PaymentStatus> RESUMABLE =
            List.of(PaymentStatus.RECEIVED, PaymentStatus.RISK_APPROVED,
                    PaymentStatus.LEDGER_PENDING, PaymentStatus.POSTED);

    private final PaymentJpaRepository payments;
    private final OutboxAppender outboxAppender;
    private final Clock clock;

    PaymentPersistenceAdapter(PaymentJpaRepository payments, OutboxAppender outboxAppender,
                              Clock clock) {
        this.payments = payments;
        this.outboxAppender = outboxAppender;
        this.clock = clock;
    }

    @Override
    @Transactional
    public PaymentView insert(NewPayment payment) {
        try {
            return payments.saveAndFlush(new PaymentEntity(payment.id(),
                    payment.clientIdempotencyKey(), payment.type(), payment.sourceAccountId(),
                    payment.destinationAccountId(), payment.amountMinor(), payment.currency(),
                    payment.description(), payment.requestedBy(), clock.instant())).toView();
        } catch (DataIntegrityViolationException e) {
            throw new DuplicateClientKeyException(payment.clientIdempotencyKey());
        }
    }

    @Override
    public Optional<PaymentView> findById(UUID paymentId) {
        return payments.findById(paymentId).map(PaymentEntity::toView);
    }

    @Override
    public Optional<PaymentView> findByClientKey(String clientIdempotencyKey) {
        return payments.findByClientIdempotencyKey(clientIdempotencyKey)
                .map(PaymentEntity::toView);
    }

    @Override
    @Transactional
    public boolean advanceStatus(UUID paymentId, PaymentStatus expected, PaymentStatus next) {
        requireLegalTransition(expected, next);
        return payments.advanceStatus(paymentId, expected, next, clock.instant()) == 1;
    }

    @Override
    @Transactional
    public boolean markPosted(UUID paymentId, PaymentStatus expected, UUID ledgerEntryId) {
        requireLegalTransition(expected, PaymentStatus.POSTED);
        return payments.markPosted(paymentId, expected, PaymentStatus.POSTED,
                ledgerEntryId, clock.instant()) == 1;
    }

    @Override
    @Transactional
    public boolean completeAndRecord(UUID paymentId, OutboxEvent completedEvent) {
        boolean claimed = payments.advanceStatus(paymentId, PaymentStatus.POSTED,
                PaymentStatus.COMPLETED, clock.instant()) == 1;
        if (claimed) {
            appendOutbox(completedEvent);
        }
        return claimed;
    }

    @Override
    @Transactional
    public boolean failAndRecord(UUID paymentId, String reason, OutboxEvent failedEvent) {
        boolean claimed = payments.markFailed(paymentId, PaymentStatus.FAILED, reason,
                clock.instant(), TERMINAL) == 1;
        if (claimed) {
            appendOutbox(failedEvent);
        }
        return claimed;
    }

    @Override
    public long dailyOutflowMinor(UUID sourceAccountId, Instant since) {
        return payments.dailyOutflow(sourceAccountId, since, PaymentStatus.FAILED);
    }

    @Override
    public List<PaymentView> findResumable(Instant idleSince, int limit) {
        return payments.findResumable(RESUMABLE, idleSince, PageRequest.of(0, limit)).stream()
                .map(PaymentEntity::toView)
                .toList();
    }

    @Override
    public PaymentPage pageByAccount(UUID accountId, int page, int size) {
        Page<PaymentEntity> result = payments
                .findBySourceAccountIdOrDestinationAccountIdOrderByCreatedAtDesc(
                        accountId, accountId, PageRequest.of(page, size));
        return new PaymentPage(result.getContent().stream().map(PaymentEntity::toView).toList(),
                page, size, result.getTotalElements());
    }

    private void appendOutbox(OutboxEvent event) {
        outboxAppender.append(event.aggregateId(), event.eventType(), event.eventVersion(),
                event.payload());
    }

    private void requireLegalTransition(PaymentStatus from, PaymentStatus to) {
        if (!from.canTransitionTo(to)) {
            throw new IllegalStateException("Illegal saga transition %s -> %s".formatted(from, to));
        }
    }

}
