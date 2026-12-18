package com.fintech.platform.intelligence.domain.model;

/**
 * A single rule's verdict. {@code name} and {@code detail} exist so the audit record can
 * answer "why was this blocked?" in words a compliance officer can act on — an
 * unexplainable score is not an acceptable answer in payments.
 */
public record RuleOutcome(String name, int score, String detail) {

    public static RuleOutcome triggered(String name, int score, String detail) {
        return new RuleOutcome(name, score, detail);
    }
}
