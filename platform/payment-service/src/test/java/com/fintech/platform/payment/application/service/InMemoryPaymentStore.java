package com.fintech.platform.payment.application.service;

import com.fintech.platform.payment.application.port.in.PaymentQueries.PaymentPage;
import com.fintech.platform.payment.application.port.in.PaymentView;
import com.fintech.platform.payment.application.port.out.PaymentStorePort;
import com.fintech.platform.payment.domain.model.PaymentStatus;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Deterministic in-memory implementation of the store contract for saga unit tests —
 * enforces the same CAS semantics as the JPA adapter so tests exercise real racing
 * behavior without a database.
 */
class InMemoryPaymentStore implements PaymentStorePort {

    final Map<UUID, PaymentView> payments = new LinkedHashMap<>();
    final List<OutboxEvent> recordedEvents = new ArrayList<>();
    long dailyOutflow = 0;

    @Override
    public PaymentView insert(NewPayment p) {
        PaymentView view = new PaymentView(p.id(), p.clientIdempotencyKey(), p.type(),
                p.sourceAccountId(), p.destinationAccountId(), p.amountMinor(), p.currency(),
                p.description(), PaymentStatus.RECEIVED, null, null, p.requestedBy(),
                Instant.now(), Instant.now());
        payments.put(p.id(), view);
        return view;
    }

    @Override
    public Optional<PaymentView> findById(UUID paymentId) {
        return Optional.ofNullable(payments.get(paymentId));
    }

    @Override
    public Optional<PaymentView> findByClientKey(String key) {
        return payments.values().stream()
                .filter(p -> p.clientIdempotencyKey().equals(key)).findFirst();
    }

    @Override
    public boolean advanceStatus(UUID id, PaymentStatus expected, PaymentStatus next) {
        return mutate(id, expected, current -> withStatus(current, next, current.failureReason(),
                current.ledgerEntryId()));
    }

    @Override
    public boolean markPosted(UUID id, PaymentStatus expected, UUID ledgerEntryId) {
        return mutate(id, expected, current -> withStatus(current, PaymentStatus.POSTED,
                current.failureReason(), ledgerEntryId));
    }

    @Override
    public boolean completeAndRecord(UUID id, OutboxEvent event) {
        boolean claimed = advanceStatus(id, PaymentStatus.POSTED, PaymentStatus.COMPLETED);
        if (claimed) {
            recordedEvents.add(event);
        }
        return claimed;
    }

    @Override
    public boolean failAndRecord(UUID id, String reason, OutboxEvent event) {
        PaymentView current = payments.get(id);
        if (current == null || current.status().isTerminal()) {
            return false;
        }
        payments.put(id, withStatus(current, PaymentStatus.FAILED, reason,
                current.ledgerEntryId()));
        recordedEvents.add(event);
        return true;
    }

    @Override
    public long dailyOutflowMinor(UUID sourceAccountId, Instant since) {
        return dailyOutflow;
    }

    @Override
    public List<PaymentView> findResumable(Instant idleSince, int limit) {
        return payments.values().stream()
                .filter(p -> p.status().isResumable())
                .limit(limit)
                .toList();
    }

    @Override
    public PaymentPage pageByAccount(UUID accountId, int page, int size) {
        return new PaymentPage(List.copyOf(payments.values()), page, size, payments.size());
    }

    private boolean mutate(UUID id, PaymentStatus expected,
                           java.util.function.UnaryOperator<PaymentView> change) {
        PaymentView current = payments.get(id);
        if (current == null || current.status() != expected) {
            return false;
        }
        payments.put(id, change.apply(current));
        return true;
    }

    private static PaymentView withStatus(PaymentView p, PaymentStatus status,
                                          String failureReason, UUID ledgerEntryId) {
        return new PaymentView(p.id(), p.clientIdempotencyKey(), p.type(), p.sourceAccountId(),
                p.destinationAccountId(), p.amountMinor(), p.currency(), p.description(),
                status, failureReason, ledgerEntryId, p.requestedBy(), p.createdAt(),
                Instant.now());
    }
}
