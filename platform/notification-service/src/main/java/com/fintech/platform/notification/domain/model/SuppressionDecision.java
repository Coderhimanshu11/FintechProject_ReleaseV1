package com.fintech.platform.notification.domain.model;

/**
 * Three outcomes, not two.
 *
 * <p>"Deferred" is deliberately distinct from "suppressed": a message held for quiet
 * hours will still be delivered, and recording it as suppressed would tell an auditor
 * the customer was never informed. A boolean cannot express that difference.
 */
public record SuppressionDecision(Outcome outcome, String reason) {

    public enum Outcome {
        SEND,
        DEFER,
        SUPPRESS
    }

    public static SuppressionDecision send() {
        return new SuppressionDecision(Outcome.SEND, null);
    }

    public static SuppressionDecision defer(String reason) {
        return new SuppressionDecision(Outcome.DEFER, reason);
    }

    public static SuppressionDecision suppress(String reason) {
        return new SuppressionDecision(Outcome.SUPPRESS, reason);
    }

    public boolean shouldSend() {
        return outcome == Outcome.SEND;
    }
}
