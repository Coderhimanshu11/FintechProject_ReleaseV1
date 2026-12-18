package com.fintech.platform.intelligence.domain.model;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

/**
 * Precomputed behavioural snapshot for one account — the read model the rules consult.
 * Windows are fixed and roll over lazily: rather than a sweeper job resetting millions
 * of rows on the hour, each read/update expires a stale window in place. O(1), no
 * background job, and the arithmetic is testable without a clock hack.
 *
 * @param knownCounterparty whether the payee has been paid before; not stored on this
 *                          row but resolved alongside it, because first-time-payee is
 *                          one of the highest-signal features in payments fraud
 */
public record AccountFeatures(
        UUID accountId,
        int paymentsLastHour,
        long amountLastHourMinor,
        int paymentsLastDay,
        long amountLastDayMinor,
        Instant windowHourStartedAt,
        Instant windowDayStartedAt,
        long lifetimePayments,
        long maxPaymentMinor,
        Instant updatedAt,
        boolean knownCounterparty
) {

    public static final Duration HOUR_WINDOW = Duration.ofHours(1);
    public static final Duration DAY_WINDOW = Duration.ofDays(1);

    /** A brand-new account: no history is itself a risk signal, never an error. */
    public static AccountFeatures empty(UUID accountId, Instant now) {
        return new AccountFeatures(accountId, 0, 0L, 0, 0L, now, now, 0L, 0L, now, false);
    }

    public boolean isNewAccount() {
        return lifetimePayments == 0;
    }

    /** Expires whichever windows have rolled over, without touching the rest. */
    public AccountFeatures withWindowsRolledOverAt(Instant now) {
        boolean hourExpired = !now.isBefore(windowHourStartedAt.plus(HOUR_WINDOW));
        boolean dayExpired = !now.isBefore(windowDayStartedAt.plus(DAY_WINDOW));
        if (!hourExpired && !dayExpired) {
            return this;
        }
        return new AccountFeatures(accountId,
                hourExpired ? 0 : paymentsLastHour,
                hourExpired ? 0L : amountLastHourMinor,
                dayExpired ? 0 : paymentsLastDay,
                dayExpired ? 0L : amountLastDayMinor,
                hourExpired ? now : windowHourStartedAt,
                dayExpired ? now : windowDayStartedAt,
                lifetimePayments, maxPaymentMinor, updatedAt, knownCounterparty);
    }

    public AccountFeatures withPaymentObserved(long amountMinor, Instant now) {
        AccountFeatures current = withWindowsRolledOverAt(now);
        return new AccountFeatures(current.accountId,
                current.paymentsLastHour + 1,
                Math.addExact(current.amountLastHourMinor, amountMinor),
                current.paymentsLastDay + 1,
                Math.addExact(current.amountLastDayMinor, amountMinor),
                current.windowHourStartedAt, current.windowDayStartedAt,
                current.lifetimePayments + 1,
                Math.max(current.maxPaymentMinor, amountMinor),
                now, current.knownCounterparty);
    }

    public AccountFeatures withKnownCounterparty(boolean known) {
        return new AccountFeatures(accountId, paymentsLastHour, amountLastHourMinor,
                paymentsLastDay, amountLastDayMinor, windowHourStartedAt, windowDayStartedAt,
                lifetimePayments, maxPaymentMinor, updatedAt, known);
    }
}
