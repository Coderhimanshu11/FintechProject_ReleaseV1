package com.fintech.platform.intelligence.adapter.in.rest;

import com.fintech.platform.intelligence.application.port.in.AssessRiskUseCase;
import com.fintech.platform.intelligence.application.port.in.InsightQueries;
import com.fintech.platform.intelligence.application.port.in.InsightQueries.AccountInsights;
import com.fintech.platform.intelligence.domain.model.RiskAssessment;
import com.fintech.platform.intelligence.domain.model.RiskDecision;
import com.fintech.platform.intelligence.domain.model.RiskRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Clock;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/v1")
class RiskController {

    private final AssessRiskUseCase assessRisk;
    private final InsightQueries insights;
    private final Clock clock;

    RiskController(AssessRiskUseCase assessRisk, InsightQueries insights, Clock clock) {
        this.assessRisk = assessRisk;
        this.insights = insights;
        this.clock = clock;
    }

    /** Called synchronously by payment-service before the ledger pivot. */
    @PostMapping("/risk/assess")
    AssessResponse assess(@Valid @RequestBody AssessRequest request) {
        RiskAssessment assessment = assessRisk.assess(new RiskRequest(request.paymentId(),
                request.accountId(), request.counterpartyAccountId(), request.amountMinor(),
                request.currency(), clock.instant()));
        return AssessResponse.from(assessment);
    }

    @GetMapping("/insights/accounts/{accountId}")
    AccountInsights accountInsights(@PathVariable UUID accountId) {
        return insights.forAccount(accountId);
    }

    record AssessRequest(
            @NotNull UUID paymentId,
            @NotNull UUID accountId,
            UUID counterpartyAccountId,
            @Positive long amountMinor,
            String currency
    ) {
    }

    record TriggeredRule(String name, int score, String detail) {
    }

    record AssessResponse(UUID paymentId, RiskDecision decision, int score,
                          List<TriggeredRule> triggeredRules, String reason) {
        static AssessResponse from(RiskAssessment assessment) {
            return new AssessResponse(assessment.paymentId(), assessment.decision(),
                    assessment.score(),
                    assessment.triggeredRules().stream()
                            .map(r -> new TriggeredRule(r.name(), r.score(), r.detail()))
                            .toList(),
                    assessment.reasonSummary());
        }
    }
}
