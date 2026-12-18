package com.fintech.platform.credit.domain.service;

import com.fintech.platform.credit.domain.model.EligibilityDecision;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class EligibilityPolicyTest {

    private static final long MAX_PRINCIPAL = 100_000_000L;
    private static final int MAX_DTI_BP = 4_000;   // 40%
    private static final int MIN_RISK = 40;

    private final EligibilityPolicy policy =
            new EligibilityPolicy(MAX_PRINCIPAL, MAX_DTI_BP, MIN_RISK);

    @Test
    void approvesAComfortableApplicant() {
        EligibilityDecision decision = policy.evaluate(true, 10_000_000L, 1_000_000L, 0L,
                200_000L, 70);

        assertThat(decision.approved()).isTrue();
        assertThat(decision.debtToIncomeBp()).isEqualTo(2_000);   // 20%
    }

    @Test
    void unverifiedIdentityBlocksEverythingElse() {
        // Reason ordering matters: a customer without KYC must not be told their income
        // is the problem, because it is not the actual blocker.
        EligibilityDecision decision = policy.evaluate(false, 10_000_000L, 0L, 0L, 200_000L, 5);

        assertThat(decision.approved()).isFalse();
        assertThat(decision.reasonCode()).isEqualTo("KYC_NOT_VERIFIED");
    }

    @Test
    void rejectsAboveTheProductMaximum() {
        EligibilityDecision decision = policy.evaluate(true, MAX_PRINCIPAL + 1, 10_000_000L, 0L,
                100_000L, 90);

        assertThat(decision.reasonCode()).isEqualTo("EXCEEDS_MAX_PRINCIPAL");
    }

    @Test
    void acceptsExactlyTheProductMaximum() {
        // Boundary: the limit is inclusive, and an off-by-one here silently rejects the
        // bank's own advertised maximum loan.
        EligibilityDecision decision = policy.evaluate(true, MAX_PRINCIPAL, 100_000_000L, 0L,
                1_000_000L, 90);

        assertThat(decision.approved()).isTrue();
    }

    @Test
    void rejectsWithoutVerifiableIncome() {
        EligibilityDecision decision = policy.evaluate(true, 1_000_000L, 0L, 0L, 50_000L, 90);

        assertThat(decision.reasonCode()).isEqualTo("NO_VERIFIABLE_INCOME");
    }

    @Test
    void rejectsBelowTheRiskThreshold() {
        EligibilityDecision decision = policy.evaluate(true, 1_000_000L, 1_000_000L, 0L,
                50_000L, MIN_RISK - 1);

        assertThat(decision.reasonCode()).isEqualTo("RISK_SCORE_BELOW_THRESHOLD");
    }

    @Test
    void acceptsExactlyTheRiskThreshold() {
        EligibilityDecision decision = policy.evaluate(true, 1_000_000L, 1_000_000L, 0L,
                50_000L, MIN_RISK);

        assertThat(decision.approved()).isTrue();
    }

    @Test
    void countsExistingObligationsTowardTheRatio() {
        // 300,000 existing + 200,000 proposed = 500,000 of 1,000,000 income = 50% > 40%.
        // Ignoring existing debt is how a bank lends to someone already over-committed.
        EligibilityDecision decision = policy.evaluate(true, 10_000_000L, 1_000_000L, 300_000L,
                200_000L, 90);

        assertThat(decision.approved()).isFalse();
        assertThat(decision.reasonCode()).isEqualTo("DEBT_TO_INCOME_TOO_HIGH");
    }

    @Test
    void acceptsExactlyTheDebtToIncomeCeiling() {
        EligibilityDecision decision = policy.evaluate(true, 10_000_000L, 1_000_000L, 200_000L,
                200_000L, 90);

        assertThat(decision.debtToIncomeBp()).isEqualTo(MAX_DTI_BP);
        assertThat(decision.approved()).isTrue();
    }

    @Test
    void everyRejectionCarriesACodeAndAnExplanation() {
        // Adverse action must be explainable. A rejection with an empty reason is a
        // regulatory problem, not just a poor error message.
        EligibilityDecision decision = policy.evaluate(false, 1L, 1L, 0L, 1L, 0);

        assertThat(decision.reasonCode()).isNotBlank();
        assertThat(decision.reason()).isNotBlank();
    }

    @Test
    void ratioMultipliesBeforeDividing() {
        // Dividing first would truncate to zero and approve everything.
        assertThat(EligibilityPolicy.ratioInBasisPoints(1L, 3L)).isEqualTo(3_333);
    }

    @Test
    void ratioTreatsZeroIncomeAsInfinite() {
        assertThat(EligibilityPolicy.ratioInBasisPoints(100L, 0L)).isEqualTo(Long.MAX_VALUE);
    }
}
