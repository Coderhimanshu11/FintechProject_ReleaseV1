package com.fintech.platform.notification.application.port.out;

import java.time.Instant;
import java.util.UUID;

/**
 * Effectively-once consumption over an at-least-once transport. Returns true exactly
 * once per event id, enforced by a primary key rather than a check-then-act.
 */
public interface ProcessedEventPort {

    boolean claim(UUID eventId, String consumer, Instant now);
}
