package com.fintech.platform.credit.domain.model;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import static org.assertj.core.api.Assertions.assertThat;

class LoanStatusTest {

    @Test
    void parkedLoansCanStillReachEitherOutcome() {
        // The whole point of the park state: the ledger's answer is unknown, so both
        // resolutions must remain reachable once it is known.
        assertThat(LoanStatus.DISBURSEMENT_PENDING.canTransitionTo(LoanStatus.ACTIVE)).isTrue();
        assertThat(LoanStatus.DISBURSEMENT_PENDING.canTransitionTo(LoanStatus.DISBURSEMENT_FAILED))
                .isTrue();
    }

    @Test
    void aParkedLoanCannotSkipStraightToClosed() {
        assertThat(LoanStatus.DISBURSEMENT_PENDING.canTransitionTo(LoanStatus.CLOSED)).isFalse();
    }

    @ParameterizedTest
    @EnumSource(value = LoanStatus.class,
            names = {"CLOSED", "WRITTEN_OFF", "DISBURSEMENT_FAILED"})
    void terminalStatusesAcceptNothing(LoanStatus terminal) {
        assertThat(terminal.isTerminal()).isTrue();
        for (LoanStatus target : LoanStatus.values()) {
            assertThat(terminal.canTransitionTo(target))
                    .as("%s -> %s", terminal, target)
                    .isFalse();
        }
    }

    @Test
    void defaultIsRecoverable() {
        // A customer who pays off a defaulted loan must be able to close it. Making
        // DEFAULTED terminal would trap them there permanently.
        assertThat(LoanStatus.DEFAULTED.canTransitionTo(LoanStatus.CLOSED)).isTrue();
        assertThat(LoanStatus.DEFAULTED.canTransitionTo(LoanStatus.WRITTEN_OFF)).isTrue();
        assertThat(LoanStatus.DEFAULTED.isTerminal()).isFalse();
    }

    @Test
    void anActiveLoanCannotBeDisbursedAgain() {
        assertThat(LoanStatus.ACTIVE.canTransitionTo(LoanStatus.ACTIVE)).isFalse();
        assertThat(LoanStatus.ACTIVE.canTransitionTo(LoanStatus.PENDING_DISBURSEMENT)).isFalse();
        assertThat(LoanStatus.ACTIVE.canTransitionTo(LoanStatus.DISBURSEMENT_PENDING)).isFalse();
    }

    @ParameterizedTest
    @EnumSource(LoanStatus.class)
    void noStatusCanTransitionToItself(LoanStatus status) {
        // Self-transition would let a CAS "succeed" without advancing anything, which
        // hides bugs by turning a stuck saga into an apparently working one.
        assertThat(status.canTransitionTo(status)).isFalse();
    }
}
