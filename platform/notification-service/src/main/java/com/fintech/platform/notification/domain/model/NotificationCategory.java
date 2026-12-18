package com.fintech.platform.notification.domain.model;

/**
 * What kind of message this is — which decides whether a customer may switch it off.
 *
 * <p>The distinction is not cosmetic. {@link #SECURITY} notices cannot be suppressed by
 * anyone, including the recipient: an attacker who has taken over a session would
 * otherwise silence "your password was changed" as their first action. Marketing, by
 * contrast, must be suppressible, and in most jurisdictions that is a legal obligation
 * rather than a courtesy.
 */
public enum NotificationCategory {

    /** Money moved, a loan was disbursed, a payment failed. Opt-out permitted but rare. */
    TRANSACTIONAL(true, true),

    /** Credential and fraud alerts. Never suppressible, never delayed by quiet hours. */
    SECURITY(false, false),

    /** Promotions. Fully suppressible and always subject to quiet hours. */
    MARKETING(true, true);

    private final boolean optOutAllowed;
    private final boolean respectsQuietHours;

    NotificationCategory(boolean optOutAllowed, boolean respectsQuietHours) {
        this.optOutAllowed = optOutAllowed;
        this.respectsQuietHours = respectsQuietHours;
    }

    public boolean optOutAllowed() {
        return optOutAllowed;
    }

    /**
     * Quiet hours delay a message; for a fraud alert that delay is the whole attack
     * window. Security notices ignore them.
     */
    public boolean respectsQuietHours() {
        return respectsQuietHours;
    }
}
