package com.fintech.platform.customer.domain.model;

import com.fintech.platform.customer.domain.exception.IllegalKycTransitionException;

import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * KYC lifecycle. A rejected customer may resubmit, so REJECTED is not terminal;
 * VERIFIED is (re-verification would be a new regulatory event, modeled separately).
 *
 * <pre>
 * NOT_STARTED → PENDING_REVIEW → VERIFIED
 *                     ↓
 *                 REJECTED → PENDING_REVIEW (resubmit)
 * </pre>
 */
public enum KycStatus {
    NOT_STARTED,
    PENDING_REVIEW,
    VERIFIED,
    REJECTED;

    private static final Map<KycStatus, Set<KycStatus>> ALLOWED = Map.of(
            NOT_STARTED, EnumSet.of(PENDING_REVIEW),
            PENDING_REVIEW, EnumSet.of(VERIFIED, REJECTED),
            REJECTED, EnumSet.of(PENDING_REVIEW),
            VERIFIED, EnumSet.noneOf(KycStatus.class));

    public boolean canTransitionTo(KycStatus next) {
        return ALLOWED.get(this).contains(next);
    }

    public void ensureCanTransitionTo(KycStatus next) {
        if (!canTransitionTo(next)) {
            throw new IllegalKycTransitionException(this, next);
        }
    }

    public boolean allowsSubmission() {
        return canTransitionTo(PENDING_REVIEW);
    }
}
