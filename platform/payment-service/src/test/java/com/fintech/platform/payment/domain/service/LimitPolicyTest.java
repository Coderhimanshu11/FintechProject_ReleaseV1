package com.fintech.platform.payment.domain.service;

import com.fintech.platform.payment.domain.exception.LimitExceededException;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LimitPolicyTest {

    private final LimitPolicy policy = new LimitPolicy(100_00, 500_00);

    @Test
    void withinBothLimitsPasses() {
        assertThatCode(() -> policy.ensureWithinLimits(100_00, 400_00))
                .doesNotThrowAnyException();
    }

    @Test
    void perPaymentLimitIsEnforced() {
        assertThatThrownBy(() -> policy.ensureWithinLimits(100_01, 0))
                .isInstanceOf(LimitExceededException.class)
                .hasMessageContaining("per-payment");
    }

    @Test
    void dailyCapCountsTheNewPayment() {
        assertThatThrownBy(() -> policy.ensureWithinLimits(100_00, 400_01))
                .isInstanceOf(LimitExceededException.class)
                .hasMessageContaining("Daily");
    }

    @Test
    void rejectsNonsensicalConfiguration() {
        assertThatThrownBy(() -> new LimitPolicy(0, 100))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
