package com.fintech.platform.notification.domain.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RetryScheduleTest {

    private static final Instant NOW = Instant.parse("2026-07-27T10:00:00Z");

    @ParameterizedTest(name = "after {0} attempt(s) wait {1} minutes")
    @CsvSource({"1, 1", "2, 5", "3, 15", "4, 60"})
    void backsOffOnAnIncreasingSchedule(int attempts, long expectedMinutes) {
        assertThat(RetrySchedule.nextAttemptAt(attempts, NOW))
                .isEqualTo(NOW.plus(Duration.ofMinutes(expectedMinutes)));
    }

    @Test
    void theTailIsLongEnoughToSurviveAProviderOutage() {
        // A schedule that exhausts in ninety seconds turns a routine hour-long provider
        // outage into permanently failed notifications.
        Instant last = RetrySchedule.nextAttemptAt(RetrySchedule.MAX_ATTEMPTS - 1, NOW);

        assertThat(Duration.between(NOW, last)).isGreaterThanOrEqualTo(Duration.ofHours(6));
    }

    @Test
    void stopsAfterTheFinalAttempt() {
        assertThat(RetrySchedule.hasAttemptsRemaining(RetrySchedule.MAX_ATTEMPTS)).isFalse();
        assertThatThrownBy(() -> RetrySchedule.nextAttemptAt(RetrySchedule.MAX_ATTEMPTS, NOW))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void hasAttemptsRemainingBeforeTheLimit() {
        assertThat(RetrySchedule.hasAttemptsRemaining(1)).isTrue();
        assertThat(RetrySchedule.hasAttemptsRemaining(RetrySchedule.MAX_ATTEMPTS - 1)).isTrue();
    }

    @Test
    void rejectsANonsenseAttemptCount() {
        assertThat(RetrySchedule.hasAttemptsRemaining(0)).isFalse();
        assertThat(RetrySchedule.hasAttemptsRemaining(-1)).isFalse();
    }

    @Test
    void neverRetriesAProviderRejection() {
        // An invalid address will be exactly as invalid in six hours. Retrying wastes
        // quota and delays the support signal the customer actually needs.
        assertThat(RetrySchedule.isRetryable(true)).isFalse();
        assertThat(RetrySchedule.isRetryable(false)).isTrue();
    }
}
