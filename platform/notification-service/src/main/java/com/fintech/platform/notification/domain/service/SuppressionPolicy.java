package com.fintech.platform.notification.domain.service;

import com.fintech.platform.notification.domain.model.NotificationCategory;
import com.fintech.platform.notification.domain.model.SuppressionDecision;

import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;

/**
 * Decides whether a message may be sent right now.
 *
 * <p>Pure domain logic: no clock of its own, no database, no Spring. Quiet hours are
 * time arithmetic, and time arithmetic that cannot be tested at 3 a.m. without waiting
 * until 3 a.m. is untested time arithmetic.
 *
 * <p>The ordering of the checks is deliberate — a security notice short-circuits every
 * other rule, because the one thing that must never happen is a fraud alert being
 * delayed or dropped by a preference the attacker controls.
 */
public final class SuppressionPolicy {

    private SuppressionPolicy() {
    }

    /**
     * @param enabled            the recipient's stored preference for this channel/category
     * @param quietHoursStart    local hour 0-23, or null for none
     * @param quietHoursEnd      local hour 0-23, or null for none
     * @param timezone           the recipient's zone; quiet hours are meaningless without it
     */
    public static SuppressionDecision evaluate(NotificationCategory category, boolean enabled,
                                               Integer quietHoursStart, Integer quietHoursEnd,
                                               ZoneId timezone, Instant now) {
        // Security first, unconditionally. Not "unless the customer opted out", not
        // "unless it is late" — a compromised account's owner must be told.
        if (category == NotificationCategory.SECURITY) {
            return SuppressionDecision.send();
        }

        if (!enabled) {
            if (!category.optOutAllowed()) {
                // Defensive: the preferences API refuses to store this, but a bad
                // migration or a direct UPDATE must not silence a mandatory notice.
                return SuppressionDecision.send();
            }
            return SuppressionDecision.suppress("RECIPIENT_OPTED_OUT");
        }

        if (category.respectsQuietHours()
                && inQuietHours(quietHoursStart, quietHoursEnd, timezone, now)) {
            // Deferred, not dropped. The retry sweep picks it up when the window closes,
            // so a customer still learns their loan was approved — just not at 4 a.m.
            return SuppressionDecision.defer("QUIET_HOURS");
        }

        return SuppressionDecision.send();
    }

    /**
     * Handles windows that cross midnight (22:00–07:00), which is the common case and
     * the one a naive {@code start <= hour && hour < end} gets wrong for every hour.
     */
    static boolean inQuietHours(Integer start, Integer end, ZoneId timezone, Instant now) {
        if (start == null || end == null || timezone == null) {
            return false;
        }
        if (start.equals(end)) {
            // An empty window, not a 24-hour one. Reading it as "always quiet" would
            // silently stop all non-security messages for that recipient forever.
            return false;
        }
        int hour = ZonedDateTime.ofInstant(now, timezone).getHour();
        if (start < end) {
            return hour >= start && hour < end;
        }
        // Crosses midnight: quiet if after the start OR before the end.
        return hour >= start || hour < end;
    }

    /** When the current quiet window ends, so a deferred message can be rescheduled. */
    public static Instant nextSendableAt(Integer quietHoursEnd, ZoneId timezone, Instant now) {
        if (quietHoursEnd == null || timezone == null) {
            return now;
        }
        ZonedDateTime local = ZonedDateTime.ofInstant(now, timezone);
        ZonedDateTime windowEnd = local.with(LocalTime.of(quietHoursEnd, 0));
        if (!windowEnd.isAfter(local)) {
            windowEnd = windowEnd.plusDays(1);
        }
        // toInstant() rather than manual arithmetic: this is the DST-correct conversion,
        // and on a spring-forward day the naive version is an hour wrong.
        return windowEnd.toInstant();
    }
}
