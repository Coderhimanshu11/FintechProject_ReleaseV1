package com.fintech.platform.credit.domain.model;

/**
 * Card lifecycle. BLOCKED is deliberately terminal: unblocking a card that a customer
 * reported lost is a re-issue decision with its own controls, not a status flip.
 */
public enum CardStatus {

    REQUESTED,
    ACTIVE,
    BLOCKED,
    EXPIRED;

    public boolean canTransact() {
        return this == ACTIVE;
    }

    public boolean canTransitionTo(CardStatus target) {
        return switch (this) {
            case REQUESTED -> target == ACTIVE || target == BLOCKED;
            case ACTIVE -> target == BLOCKED || target == EXPIRED;
            case BLOCKED, EXPIRED -> false;
        };
    }
}
