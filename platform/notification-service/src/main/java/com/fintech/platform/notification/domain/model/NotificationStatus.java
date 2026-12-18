package com.fintech.platform.notification.domain.model;

import java.util.EnumSet;
import java.util.Set;

/**
 * Delivery lifecycle.
 *
 * <p>{@link #SENT} means "the provider accepted it", which is not the same as
 * {@link #DELIVERED} ("it reached the person"). Collapsing the two would make the
 * platform unable to distinguish a working email pipeline from one that is being
 * accepted and silently dropped — the failure mode in design §8 F2.
 */
public enum NotificationStatus {

    PENDING,
    SENT,
    DELIVERED,
    FAILED,
    /** Deliberately not sent: preference, quiet hours, or a deleted recipient. */
    SUPPRESSED;

    private static final Set<NotificationStatus> TERMINAL =
            EnumSet.of(DELIVERED, SUPPRESSED);

    public boolean isTerminal() {
        return TERMINAL.contains(this);
    }

    public boolean canTransitionTo(NotificationStatus target) {
        return switch (this) {
            case PENDING -> target == SENT || target == FAILED || target == SUPPRESSED;
            // A provider can report delivery after acceptance, or a bounce after it.
            case SENT -> target == DELIVERED || target == FAILED;
            // FAILED is not terminal: an operator redrive returns it to PENDING.
            case FAILED -> target == PENDING;
            case DELIVERED, SUPPRESSED -> false;
        };
    }
}
