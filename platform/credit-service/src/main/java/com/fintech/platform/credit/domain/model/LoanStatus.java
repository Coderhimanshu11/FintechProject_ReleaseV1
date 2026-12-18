package com.fintech.platform.credit.domain.model;

import java.util.EnumSet;
import java.util.Set;

/**
 * Loan lifecycle as an explicit state machine.
 *
 * <p>Legal transitions live here rather than scattered across service methods, so an
 * illegal move is impossible to express instead of merely unlikely. {@link
 * #DISBURSEMENT_PENDING} is the park state: the ledger's outcome is unknown, the loan is
 * neither disbursed nor failed, and only the recovery job may resolve it.
 */
public enum LoanStatus {

    PENDING_DISBURSEMENT,
    DISBURSEMENT_PENDING,
    ACTIVE,
    CLOSED,
    DEFAULTED,
    WRITTEN_OFF,
    DISBURSEMENT_FAILED;

    private static final Set<LoanStatus> TERMINAL =
            EnumSet.of(CLOSED, WRITTEN_OFF, DISBURSEMENT_FAILED);

    public boolean isTerminal() {
        return TERMINAL.contains(this);
    }

    public boolean canTransitionTo(LoanStatus target) {
        return switch (this) {
            case PENDING_DISBURSEMENT ->
                    target == ACTIVE || target == DISBURSEMENT_PENDING || target == DISBURSEMENT_FAILED;
            // A parked loan may still fail or succeed once the ledger's answer is known.
            case DISBURSEMENT_PENDING ->
                    target == ACTIVE || target == DISBURSEMENT_FAILED;
            case ACTIVE -> target == CLOSED || target == DEFAULTED;
            // Default is recoverable: a customer who pays off a defaulted loan closes it.
            case DEFAULTED -> target == CLOSED || target == WRITTEN_OFF;
            case CLOSED, WRITTEN_OFF, DISBURSEMENT_FAILED -> false;
        };
    }
}
