package com.fintech.platform.payment.domain.model;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PaymentStatusTest {

    @Test
    void happyPathTransitionsAreLegal() {
        assertThat(PaymentStatus.RECEIVED.canTransitionTo(PaymentStatus.RISK_APPROVED)).isTrue();
        assertThat(PaymentStatus.RISK_APPROVED.canTransitionTo(PaymentStatus.POSTED)).isTrue();
        assertThat(PaymentStatus.POSTED.canTransitionTo(PaymentStatus.COMPLETED)).isTrue();
    }

    @Test
    void parkAndResumeTransitionsAreLegal() {
        assertThat(PaymentStatus.RISK_APPROVED.canTransitionTo(PaymentStatus.LEDGER_PENDING)).isTrue();
        assertThat(PaymentStatus.LEDGER_PENDING.canTransitionTo(PaymentStatus.LEDGER_PENDING)).isTrue();
        assertThat(PaymentStatus.LEDGER_PENDING.canTransitionTo(PaymentStatus.POSTED)).isTrue();
    }

    @Test
    void moneyNeverMovesBackwards() {
        assertThat(PaymentStatus.POSTED.canTransitionTo(PaymentStatus.FAILED)).isFalse();
        assertThat(PaymentStatus.POSTED.canTransitionTo(PaymentStatus.RECEIVED)).isFalse();
        assertThat(PaymentStatus.COMPLETED.canTransitionTo(PaymentStatus.FAILED)).isFalse();
    }

    @Test
    void terminalStatesAcceptNothing() {
        for (PaymentStatus next : PaymentStatus.values()) {
            assertThat(PaymentStatus.COMPLETED.canTransitionTo(next)).isFalse();
            assertThat(PaymentStatus.FAILED.canTransitionTo(next)).isFalse();
        }
        assertThat(PaymentStatus.COMPLETED.isTerminal()).isTrue();
        assertThat(PaymentStatus.FAILED.isTerminal()).isTrue();
        assertThat(PaymentStatus.LEDGER_PENDING.isTerminal()).isFalse();
    }
}
