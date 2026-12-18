package com.fintech.platform.intelligence.domain.model;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class AccountFeaturesTest {

    private static final Instant START = Instant.parse("2026-07-26T12:00:00Z");
    private static final UUID ACCOUNT = UUID.randomUUID();

    @Test
    void observingPaymentsAccumulatesAllWindows() {
        AccountFeatures features = AccountFeatures.empty(ACCOUNT, START)
                .withPaymentObserved(1_000L, START)
                .withPaymentObserved(2_500L, START.plusSeconds(60));

        assertThat(features.paymentsLastHour()).isEqualTo(2);
        assertThat(features.amountLastHourMinor()).isEqualTo(3_500L);
        assertThat(features.paymentsLastDay()).isEqualTo(2);
        assertThat(features.lifetimePayments()).isEqualTo(2);
        assertThat(features.maxPaymentMinor()).isEqualTo(2_500L);
        assertThat(features.isNewAccount()).isFalse();
    }

    @Test
    void hourWindowRollsOverWithoutTouchingTheDayWindow() {
        AccountFeatures features = AccountFeatures.empty(ACCOUNT, START)
                .withPaymentObserved(1_000L, START)
                .withWindowsRolledOverAt(START.plus(Duration.ofHours(1)));

        assertThat(features.paymentsLastHour()).isZero();
        assertThat(features.amountLastHourMinor()).isZero();
        assertThat(features.paymentsLastDay()).isEqualTo(1);
        assertThat(features.amountLastDayMinor()).isEqualTo(1_000L);
        // Lifetime stats survive every rollover — they are the behavioural baseline.
        assertThat(features.lifetimePayments()).isEqualTo(1);
        assertThat(features.maxPaymentMinor()).isEqualTo(1_000L);
    }

    @Test
    void dayRolloverClearsBothWindows() {
        AccountFeatures features = AccountFeatures.empty(ACCOUNT, START)
                .withPaymentObserved(1_000L, START)
                .withWindowsRolledOverAt(START.plus(Duration.ofDays(1)));

        assertThat(features.paymentsLastHour()).isZero();
        assertThat(features.paymentsLastDay()).isZero();
        assertThat(features.lifetimePayments()).isEqualTo(1);
    }

    @Test
    void windowsWithinBoundsAreLeftAlone() {
        AccountFeatures observed = AccountFeatures.empty(ACCOUNT, START)
                .withPaymentObserved(1_000L, START);

        assertThat(observed.withWindowsRolledOverAt(START.plusSeconds(59)))
                .isEqualTo(observed);
    }

    @Test
    void emptyAccountIsMarkedNew() {
        assertThat(AccountFeatures.empty(ACCOUNT, START).isNewAccount()).isTrue();
    }
}
