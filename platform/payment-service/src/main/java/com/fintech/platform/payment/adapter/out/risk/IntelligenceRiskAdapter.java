package com.fintech.platform.payment.adapter.out.risk;

import com.fintech.platform.payment.application.port.in.PaymentView;
import com.fintech.platform.payment.application.port.out.RiskPort;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientException;

/**
 * Translates every failure mode of the risk engine into {@link RiskDecision#UNAVAILABLE}
 * so the saga applies one policy in one place. Note what is deliberately absent: this
 * adapter never decides to approve on failure — that judgement belongs to payment.
 */
@Component
@ConditionalOnProperty(name = "payment.risk.enabled", havingValue = "true")
class IntelligenceRiskAdapter implements RiskPort {

    private static final Logger log = LoggerFactory.getLogger(IntelligenceRiskAdapter.class);

    private final IntelligenceRiskClient client;

    IntelligenceRiskAdapter(IntelligenceRiskClient client) {
        this.client = client;
    }

    @Override
    public RiskDecision assess(PaymentView payment) {
        try {
            var response = client.assess(new IntelligenceRiskClient.AssessRequest(
                    payment.id(), payment.sourceAccountId(), payment.destinationAccountId(),
                    payment.amountMinor(), payment.currency()));
            if (response == null) {
                return RiskDecision.UNAVAILABLE;
            }
            RiskDecision decision = switch (response.decision()) {
                case "APPROVE" -> RiskDecision.APPROVED;
                case "REVIEW" -> RiskDecision.REVIEW;
                case "REJECT" -> RiskDecision.REJECTED;
                default -> RiskDecision.UNAVAILABLE;
            };
            if (decision == RiskDecision.REJECTED || decision == RiskDecision.REVIEW) {
                log.info("Risk engine returned {} for payment {} (score {}): {}",
                        decision, payment.id(), response.score(), response.reason());
            }
            return decision;
        } catch (RestClientException | io.github.resilience4j.circuitbreaker.CallNotPermittedException e) {
            log.warn("Risk engine unavailable for payment {}: {}", payment.id(), e.getMessage());
            return RiskDecision.UNAVAILABLE;
        }
    }
}
