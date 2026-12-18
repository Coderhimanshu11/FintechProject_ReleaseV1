package com.fintech.platform.payment.application.port.out;

import java.util.Optional;
import java.util.UUID;

/**
 * Redis fast path for client idempotency. Strictly an optimization: implementations
 * fail OPEN (cache loss degrades latency, never correctness — the DB unique constraint
 * is the source of truth, review F7).
 */
public interface IdempotencyCachePort {

    Optional<UUID> lookup(String clientIdempotencyKey);

    void remember(String clientIdempotencyKey, UUID paymentId);
}
