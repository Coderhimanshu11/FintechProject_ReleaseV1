package com.fintech.platform.intelligence.domain.model;

public enum RiskDecision {
    APPROVE,
    /** Approved, but the payment is flagged for post-hoc review. */
    REVIEW,
    REJECT
}
