package com.fintech.platform.customer.domain.model;

import com.fintech.platform.customer.domain.exception.IllegalKycTransitionException;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class KycStatusTest {

    @Test
    void happyPathIsNotStartedToVerified() {
        assertThat(KycStatus.NOT_STARTED.canTransitionTo(KycStatus.PENDING_REVIEW)).isTrue();
        assertThat(KycStatus.PENDING_REVIEW.canTransitionTo(KycStatus.VERIFIED)).isTrue();
    }

    @Test
    void rejectedCustomersMayResubmit() {
        assertThat(KycStatus.PENDING_REVIEW.canTransitionTo(KycStatus.REJECTED)).isTrue();
        assertThat(KycStatus.REJECTED.canTransitionTo(KycStatus.PENDING_REVIEW)).isTrue();
        assertThat(KycStatus.REJECTED.allowsSubmission()).isTrue();
    }

    @Test
    void verifiedIsTerminal() {
        for (KycStatus next : KycStatus.values()) {
            assertThat(KycStatus.VERIFIED.canTransitionTo(next)).isFalse();
        }
        assertThat(KycStatus.VERIFIED.allowsSubmission()).isFalse();
    }

    @Test
    void decisionsCannotSkipReview() {
        assertThat(KycStatus.NOT_STARTED.canTransitionTo(KycStatus.VERIFIED)).isFalse();
        assertThatThrownBy(() -> KycStatus.NOT_STARTED.ensureCanTransitionTo(KycStatus.VERIFIED))
                .isInstanceOf(IllegalKycTransitionException.class);
        assertThatCode(() -> KycStatus.PENDING_REVIEW.ensureCanTransitionTo(KycStatus.VERIFIED))
                .doesNotThrowAnyException();
    }
}
