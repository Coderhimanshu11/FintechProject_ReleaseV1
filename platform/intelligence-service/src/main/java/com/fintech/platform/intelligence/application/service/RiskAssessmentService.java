package com.fintech.platform.intelligence.application.service;

import com.fintech.platform.intelligence.application.port.in.AssessRiskUseCase;
import com.fintech.platform.intelligence.application.port.out.AssessmentStorePort;
import com.fintech.platform.intelligence.application.port.out.FeatureStorePort;
import com.fintech.platform.intelligence.domain.model.AccountFeatures;
import com.fintech.platform.intelligence.domain.model.RiskAssessment;
import com.fintech.platform.intelligence.domain.model.RiskRequest;
import com.fintech.platform.intelligence.domain.model.RuleOutcome;
import com.fintech.platform.intelligence.domain.rules.RuleEngine;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

/**
 * The synchronous, latency-budgeted decision. Everything expensive already happened
 * asynchronously: this method does one indexed feature read, runs pure in-memory rules,
 * and writes one audit row.
 *
 * <p>The stored assessment is both the audit answer to "why was this blocked?" and, over
 * time, the labelled dataset a model would train on — which is why every decision is
 * recorded, not just the rejections.
 */
@Service
public class RiskAssessmentService implements AssessRiskUseCase {

    private static final Logger log = LoggerFactory.getLogger(RiskAssessmentService.class);

    private final FeatureStorePort features;
    private final AssessmentStorePort assessments;
    private final RuleEngine ruleEngine;
    private final Clock clock;
    private final MeterRegistry meterRegistry;
    private final Timer latencyTimer;

    public RiskAssessmentService(FeatureStorePort features, AssessmentStorePort assessments,
                                 RuleEngine ruleEngine, Clock clock,
                                 MeterRegistry meterRegistry) {
        this.features = features;
        this.assessments = assessments;
        this.ruleEngine = ruleEngine;
        this.clock = clock;
        this.meterRegistry = meterRegistry;
        this.latencyTimer = Timer.builder("risk_assessment_latency")
                .description("Synchronous risk decision latency — the service SLO")
                // Histogram buckets, not client-side percentiles. Percentiles computed
                // per-instance cannot be aggregated: averaging three pods' p99 values is
                // not the fleet p99, and the SLO is a fleet-level statement. Buckets add
                // up correctly, so histogram_quantile() over a sum() is meaningful.
                .publishPercentileHistogram()
                .minimumExpectedValue(Duration.ofMillis(1))
                .maximumExpectedValue(Duration.ofMillis(500))
                .serviceLevelObjectives(Duration.ofMillis(50))
                .register(meterRegistry);
    }

    @Override
    @Transactional
    public RiskAssessment assess(RiskRequest request) {
        var replay = assessments.findByPaymentId(request.paymentId());
        if (replay.isPresent()) {
            return replay.get();
        }

        long startNanos = System.nanoTime();
        Instant now = clock.instant();
        AccountFeatures accountFeatures = features.load(request.accountId(),
                request.counterpartyAccountId(), now);
        RiskAssessment assessment = ruleEngine.assess(request, accountFeatures);
        long latencyMillis = Duration.ofNanos(System.nanoTime() - startNanos).toMillis();

        assessments.save(assessment, request.amountMinor(), latencyMillis, now);
        latencyTimer.record(Duration.ofNanos(System.nanoTime() - startNanos));
        meterRegistry.counter("risk_assessments_total",
                "decision", assessment.decision().name()).increment();
        for (RuleOutcome outcome : assessment.triggeredRules()) {
            meterRegistry.counter("risk_rules_triggered_total", "rule", outcome.name()).increment();
        }
        if (assessment.decision() != com.fintech.platform.intelligence.domain.model.RiskDecision.APPROVE) {
            log.info("Payment {} scored {} -> {}: {}", request.paymentId(), assessment.score(),
                    assessment.decision(), assessment.reasonSummary());
        }
        return assessment;
    }
}
