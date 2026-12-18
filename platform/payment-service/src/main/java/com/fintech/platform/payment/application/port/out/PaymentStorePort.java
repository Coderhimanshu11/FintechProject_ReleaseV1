package com.fintech.platform.payment.application.port.out;

import com.fintech.platform.payment.application.port.in.PaymentQueries.PaymentPage;
import com.fintech.platform.payment.application.port.in.PaymentView;
import com.fintech.platform.payment.domain.model.PaymentStatus;
import com.fintech.platform.payment.domain.model.PaymentType;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Persistence port for the saga. Every state advance is a compare-and-set on the
 * expected status, so live requests, retries, and the recovery scheduler can race
 * without corrupting the machine — losers observe {@code false} and reload.
 *
 * <p>The event-recording variants compose the status CAS and the outbox insert in one
 * database transaction (implemented in the adapter): a payment can never be COMPLETED
 * without its event durably queued, and vice versa.
 */
public interface PaymentStorePort {

    PaymentView insert(NewPayment payment) throws DuplicateClientKeyException;

    Optional<PaymentView> findById(UUID paymentId);

    Optional<PaymentView> findByClientKey(String clientIdempotencyKey);

    boolean advanceStatus(UUID paymentId, PaymentStatus expected, PaymentStatus next);

    boolean markPosted(UUID paymentId, PaymentStatus expected, UUID ledgerEntryId);

    boolean completeAndRecord(UUID paymentId, OutboxEvent completedEvent);

    boolean failAndRecord(UUID paymentId, String reason, OutboxEvent failedEvent);

    long dailyOutflowMinor(UUID sourceAccountId, Instant since);

    List<PaymentView> findResumable(Instant idleSince, int limit);

    PaymentPage pageByAccount(UUID accountId, int page, int size);

    record NewPayment(UUID id, String clientIdempotencyKey, PaymentType type,
                      UUID sourceAccountId, UUID destinationAccountId, long amountMinor,
                      String currency, String description, String requestedBy) {
    }

    record OutboxEvent(String aggregateId, String eventType, int eventVersion, Object payload) {
    }

    class DuplicateClientKeyException extends RuntimeException {
        public DuplicateClientKeyException(String key) {
            super("client idempotency key already used: " + key);
        }
    }
}
