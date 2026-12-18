package com.fintech.platform.credit.application.port.out;

import java.time.Instant;
import java.util.UUID;

/**
 * Effectively-once consumption over an at-least-once transport.
 *
 * <p>{@link #claim} returns true exactly once per event id, enforced by a primary key
 * rather than by a check-then-act — the latter has a race window that a busy consumer
 * group will find.
 */
public interface ProcessedEventPort {

    boolean claim(UUID eventId, String consumer, Instant now);

    void upsert(UUID customerId, boolean kycVerified, long monthlyIncomeMinor, Instant now);
}
