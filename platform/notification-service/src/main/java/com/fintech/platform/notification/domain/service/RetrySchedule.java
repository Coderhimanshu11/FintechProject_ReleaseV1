package com.fintech.platform.notification.domain.service;

import java.time.Duration;
import java.time.Instant;

/**
 * Backoff for provider failures.
 *
 * <p>The tail is long on purpose: 1m, 5m, 15m, 1h, 6h. A provider outage lasting an hour
 * is routine, and a schedule that exhausts five attempts in ninety seconds turns a
 * recoverable blip into a permanently failed notification. The cost of waiting is a late
 * message; the cost of giving up is a message the customer never receives.
 */
public final class RetrySchedule {

    private static final Duration[] BACKOFF = {
            Duration.ofMinutes(1),
            Duration.ofMinutes(5),
            Duration.ofMinutes(15),
            Duration.ofHours(1),
            Duration.ofHours(6)
    };

    /**
     * N waits sit <em>between</em> N+1 attempts. Setting this to {@code BACKOFF.length}
     * makes the last interval unreachable — retries would silently give up after an hour
     * while the schedule claimed to stretch to six.
     */
    public static final int MAX_ATTEMPTS = BACKOFF.length + 1;

    private RetrySchedule() {
    }

    /**
     * @param attemptsSoFar number of attempts already made (1 after the first failure)
     * @return when to try next, or empty when the schedule is exhausted
     */
    public static Instant nextAttemptAt(int attemptsSoFar, Instant now) {
        if (!hasAttemptsRemaining(attemptsSoFar)) {
            throw new IllegalArgumentException(
                    "no attempts remaining after " + attemptsSoFar + " tries");
        }
        return now.plus(BACKOFF[attemptsSoFar - 1]);
    }

    public static boolean hasAttemptsRemaining(int attemptsSoFar) {
        return attemptsSoFar >= 1 && attemptsSoFar < MAX_ATTEMPTS;
    }

    /**
     * A 4xx from the provider is an answer, not a blip: an invalid address or a hard
     * bounce will be exactly as invalid in six hours. Retrying it wastes quota and delays
     * the support signal the customer actually needs.
     */
    public static boolean isRetryable(boolean providerRejectedRequest) {
        return !providerRejectedRequest;
    }
}
