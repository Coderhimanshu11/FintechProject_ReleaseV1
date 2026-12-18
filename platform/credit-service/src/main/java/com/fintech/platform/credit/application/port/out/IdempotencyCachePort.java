package com.fintech.platform.credit.application.port.out;

import java.util.Optional;
import java.util.UUID;

/**
 * Redis fast path for client idempotency. Strictly an optimisation: implementations fail
 * OPEN, because cache loss must degrade latency and never correctness. The database
 * unique constraint is the source of truth (design §10).
 */
public interface IdempotencyCachePort {

    Optional<UUID> lookup(String clientIdempotencyKey);

    void remember(String clientIdempotencyKey, UUID aggregateId);
}
