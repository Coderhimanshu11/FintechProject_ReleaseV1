package com.fintech.platform.credit.domain.service;

import com.fintech.platform.credit.domain.model.EligibilityDecision;

/**
 * Deterministic underwriting rules.
 *
 * <p>Deliberately a rule table rather than a model. Every rejection here can be explained
 * to a regulator in one sentence, which is a legal requirement for adverse action —
 * "the model said no" is not an explanation. Scoring moves to intelligence-service once
 * real labelled repayment outcomes exist; see design §23.
 *
 * <p>Pure function of its inputs, so the decision is reproducible from the stored
 * snapshot years later.
 */
public final class EligibilityPolicy {

    private final long maxPrincipalMinor;
    private final int maxDebtToIncomeBp;
    private final int minRiskScore;

    public EligibilityPolicy(long maxPrincipalMinor, int maxDebtToIncomeBp, int minRiskScore) {
        this.maxPrincipalMinor = maxPrincipalMinor;
        this.maxDebtToIncomeBp = maxDebtToIncomeBp;
        this.minRiskScore = minRiskScore;
    }

    /**
     * @param kycVerified          local projection, not a live call (design §23)
     * @param monthlyIncomeMinor   declared income
     * @param existingObligationsMinor total monthly obligations already outstanding
     * @param riskScore            snapshot from intelligence-service, 0-100
     */
    public EligibilityDecision evaluate(boolean kycVerified, long principalMinor,
                                        long monthlyIncomeMinor, long existingObligationsMinor,
                                        long proposedEmiMinor, int riskScore) {
        // Order matters: the most fundamental reason wins, so a customer without KYC is
        // never told "your income is too low" when that is not the real blocker.
        if (!kycVerified) {
            return EligibilityDecision.rejected("KYC_NOT_VERIFIED",
                    "Identity verification must be complete before credit can be extended");
        }
        if (principalMinor > maxPrincipalMinor) {
            return EligibilityDecision.rejected("EXCEEDS_MAX_PRINCIPAL",
                    "Requested amount exceeds the maximum for this product");
        }
        if (monthlyIncomeMinor <= 0) {
            return EligibilityDecision.rejected("NO_VERIFIABLE_INCOME",
                    "No verifiable monthly income on file");
        }
        if (riskScore < minRiskScore) {
            return EligibilityDecision.rejected("RISK_SCORE_BELOW_THRESHOLD",
                    "Credit risk assessment did not meet the threshold for this product");
        }

        long totalObligations = Math.addExact(existingObligationsMinor, proposedEmiMinor);
        // Basis points throughout: integer arithmetic, no floating-point comparison.
        long dtiBp = ratioInBasisPoints(totalObligations, monthlyIncomeMinor);
        if (dtiBp > maxDebtToIncomeBp) {
            return EligibilityDecision.rejected("DEBT_TO_INCOME_TOO_HIGH",
                    "Total monthly obligations would exceed the permitted share of income");
        }

        return EligibilityDecision.approved(dtiBp);
    }

    /**
     * Multiplies before dividing so no precision is lost to integer truncation.
     * {@code multiplyExact} throws rather than wrapping: a silently negative
     * debt-to-income ratio would approve every loan it touched.
     */
    static long ratioInBasisPoints(long numerator, long denominator) {
        if (denominator <= 0L) {
            return Long.MAX_VALUE;
        }
        return Math.multiplyExact(numerator, 10_000L) / denominator;
    }
}
