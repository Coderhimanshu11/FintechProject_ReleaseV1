package com.fintech.platform.credit.domain.model;

/**
 * Underwriting lifecycle. Rejected applications are kept, not deleted: adverse-action
 * decisions must remain explainable long after the customer has been told.
 */
public enum ApplicationStatus {

    RECEIVED,
    UNDER_REVIEW,
    APPROVED,
    REJECTED,
    DISBURSED;

    public boolean canTransitionTo(ApplicationStatus target) {
        return switch (this) {
            case RECEIVED -> target == UNDER_REVIEW || target == APPROVED || target == REJECTED;
            case UNDER_REVIEW -> target == APPROVED || target == REJECTED;
            case APPROVED -> target == DISBURSED;
            case REJECTED, DISBURSED -> false;
        };
    }

    public boolean isDecided() {
        return this == APPROVED || this == REJECTED || this == DISBURSED;
    }
}
