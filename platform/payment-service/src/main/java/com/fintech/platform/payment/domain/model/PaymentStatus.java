package com.fintech.platform.payment.domain.model;

import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * The payment saga state machine. Every persisted transition is validated against this
 * table; recovery and live requests race safely because advancing is a compare-and-set
 * on the expected state.
 *
 * <pre>
 * RECEIVED → RISK_APPROVED → (LEDGER_PENDING ⇄) POSTED → COMPLETED
 *     ↘━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━→ FAILED
 * </pre>
 *
 * LEDGER_PENDING permits a self-transition: re-parking refreshes {@code updated_at}
 * so the recovery scheduler backs off naturally while the ledger stays unreachable.
 */
public enum PaymentStatus {
    RECEIVED,
    RISK_APPROVED,
    LEDGER_PENDING,
    POSTED,
    COMPLETED,
    FAILED;

    private static final Map<PaymentStatus, Set<PaymentStatus>> ALLOWED = Map.of(
            RECEIVED, EnumSet.of(RISK_APPROVED, FAILED),
            RISK_APPROVED, EnumSet.of(LEDGER_PENDING, POSTED, FAILED),
            LEDGER_PENDING, EnumSet.of(LEDGER_PENDING, POSTED, FAILED),
            POSTED, EnumSet.of(COMPLETED),
            COMPLETED, EnumSet.noneOf(PaymentStatus.class),
            FAILED, EnumSet.noneOf(PaymentStatus.class));

    public boolean canTransitionTo(PaymentStatus next) {
        return ALLOWED.get(this).contains(next);
    }

    public boolean isTerminal() {
        return this == COMPLETED || this == FAILED;
    }

    /** States the recovery scheduler is allowed to resume. */
    public boolean isResumable() {
        return !isTerminal();
    }
}
