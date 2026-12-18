package com.fintech.platform.credit.domain.model;

/**
 * The outcome of underwriting, carrying its own reason.
 *
 * <p>A bare boolean would force the caller to reconstruct <em>why</em>, and the reason is
 * not a nicety here: adverse-action notices are a regulatory obligation, and the reason
 * code is what gets stored, audited, and shown to the customer.
 */
public record EligibilityDecision(boolean approved, String reasonCode, String reason,
                                  long debtToIncomeBp) {

    public static EligibilityDecision approved(long debtToIncomeBp) {
        return new EligibilityDecision(true, "APPROVED", "Meets all product criteria", debtToIncomeBp);
    }

    public static EligibilityDecision rejected(String reasonCode, String reason) {
        return new EligibilityDecision(false, reasonCode, reason, 0L);
    }
}
