package com.fintech.platform.intelligence.application.port.out;

import java.time.Instant;
import java.util.UUID;

/**
 * Effectively-once consumption over an at-least-once broker (review F5). The claim is
 * an insert: if it conflicts, another delivery of the same event already won.
 */
public interface ProcessedEventPort {

    /** @return true if this consumer may process the event; false if already handled. */
    boolean claim(UUID eventId, String consumer, Instant now);
}
