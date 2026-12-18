package com.fintech.platform.intelligence.domain.rules;

import com.fintech.platform.intelligence.domain.model.AccountFeatures;
import com.fintech.platform.intelligence.domain.model.RiskAssessment;
import com.fintech.platform.intelligence.domain.model.RiskDecision;
import com.fintech.platform.intelligence.domain.model.RiskRequest;
import com.fintech.platform.intelligence.domain.model.RuleOutcome;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class RuleEngineTest {

    private static final Instant NOW = Instant.parse("2026-07-26T12:00:00Z");
    private static final UUID ACCOUNT = UUID.randomUUID();
    private static final UUID COUNTERPARTY = UUID.randomUUID();

    private final RuleThresholds thresholds = new RuleThresholds(
            5, 500_000L, 200_000L, 10, 40, 70);
    private final RuleEngine engine = new RuleEngine(Rules.standard(thresholds), thresholds);

    private RiskRequest request(long amountMinor) {
        return new RiskRequest(UUID.randomUUID(), ACCOUNT, COUNTERPARTY, amountMinor, "USD", NOW);
    }

    /** An established account making an ordinary payment must sail through. */
    private AccountFeatures establishedAccount() {
        return new AccountFeatures(ACCOUNT, 1, 5_000L, 4, 20_000L, NOW, NOW,
                200L, 50_000L, NOW, true);
    }

    @Test
    void ordinaryPaymentFromEstablishedAccountIsApproved() {
        RiskAssessment assessment = engine.assess(request(10_000L), establishedAccount());

        assertThat(assessment.decision()).isEqualTo(RiskDecision.APPROVE);
        assertThat(assessment.score()).isZero();
        assertThat(assessment.triggeredRules()).isEmpty();
    }

    @Test
    void velocityBurstTriggersAndExplainsItself() {
        AccountFeatures burst = new AccountFeatures(ACCOUNT, 6, 5_000L, 6, 5_000L, NOW, NOW,
                200L, 50_000L, NOW, true);

        RiskAssessment assessment = engine.assess(request(1_000L), burst);

        assertThat(assessment.triggeredRules()).extracting(RuleOutcome::name)
                .contains("VELOCITY_COUNT");
        assertThat(assessment.reasonSummary()).contains("6 payments in the last hour");
    }

    @Test
    void hourlyAmountRuleCountsTheRequestItself() {
        // 495k spent + a 10k request crosses the 500k hourly ceiling, even though
        // neither number alone does.
        AccountFeatures features = new AccountFeatures(ACCOUNT, 2, 495_000L, 2, 495_000L,
                NOW, NOW, 200L, 500_000L, NOW, true);

        RiskAssessment assessment = engine.assess(request(10_000L), features);

        assertThat(assessment.triggeredRules()).extracting(RuleOutcome::name)
                .contains("VELOCITY_AMOUNT");
    }

    @Test
    void amountAnomalyStaysSilentForAccountsWithoutABaseline() {
        AccountFeatures newAccount = AccountFeatures.empty(ACCOUNT, NOW)
                .withKnownCounterparty(true);

        RiskAssessment assessment = engine.assess(request(999_999L), newAccount);

        assertThat(assessment.triggeredRules()).extracting(RuleOutcome::name)
                .doesNotContain("AMOUNT_ANOMALY")
                .contains("NEW_ACCOUNT");
    }

    @Test
    void amountAnomalyFiresAgainstAnEstablishedBaseline() {
        RiskAssessment assessment = engine.assess(request(600_000L), establishedAccount());

        assertThat(assessment.triggeredRules()).extracting(RuleOutcome::name)
                .contains("AMOUNT_ANOMALY");
    }

    @Test
    void hugeBaselineDoesNotOverflowIntoFalsePositives() {
        AccountFeatures whale = new AccountFeatures(ACCOUNT, 0, 0L, 0, 0L, NOW, NOW,
                10L, Long.MAX_VALUE / 2, NOW, true);

        RiskAssessment assessment = engine.assess(request(1_000L), whale);

        assertThat(assessment.triggeredRules()).extracting(RuleOutcome::name)
                .doesNotContain("AMOUNT_ANOMALY");
    }

    @Test
    void firstTimeCounterpartyTriggersOnlyWhenUnknown() {
        AccountFeatures unknownPayee = establishedAccount().withKnownCounterparty(false);

        assertThat(engine.assess(request(1_000L), unknownPayee).triggeredRules())
                .extracting(RuleOutcome::name).contains("FIRST_TIME_COUNTERPARTY");
        assertThat(engine.assess(request(1_000L), establishedAccount()).triggeredRules())
                .extracting(RuleOutcome::name).doesNotContain("FIRST_TIME_COUNTERPARTY");
    }

    @Test
    void moderateSignalsAloneOnlyFlagForReview() {
        // Large amount (30) alone sits below the reject threshold of 70.
        AccountFeatures features = establishedAccount();

        RiskAssessment assessment = engine.assess(request(250_000L), features);

        assertThat(assessment.score()).isLessThan(70);
        assertThat(assessment.decision()).isIn(RiskDecision.APPROVE, RiskDecision.REVIEW);
    }

    @Test
    void combinationOfWeakSignalsRejects() {
        // New account (15) + first-time payee (20) + large amount (30) + hourly
        // amount (40) = 105: no single signal blocks, the combination does.
        AccountFeatures newAccount = AccountFeatures.empty(ACCOUNT, NOW);

        RiskAssessment assessment = engine.assess(request(600_000L), newAccount);

        assertThat(assessment.score()).isGreaterThanOrEqualTo(70);
        assertThat(assessment.decision()).isEqualTo(RiskDecision.REJECT);
        assertThat(assessment.triggeredRules()).hasSizeGreaterThan(2);
    }
}
