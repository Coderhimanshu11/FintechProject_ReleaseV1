package com.fintech.platform.payment.application.port.out;

import com.fintech.platform.payment.application.port.in.PaymentView;

/**
 * Pre-pivot risk decision with a strict latency budget (design §9).
 *
 * <p>{@link RiskDecision#UNAVAILABLE} is a first-class outcome, not an exception: when
 * the risk engine is slow, down, or circuit-broken, <em>payment</em> decides what to do
 * with that (see {@code PaymentSaga}), because whether money moves is a payment concern.
 * Intelligence never gets to block a payment by failing.
 */
public interface RiskPort {

    RiskDecision assess(PaymentView payment);

    enum RiskDecision {
        APPROVED,
        /** Approved but flagged for post-hoc review — money still moves. */
        REVIEW,
        REJECTED,
        UNAVAILABLE
    }
}
