package com.fintech.platform.payment.adapter.out.risk;

import com.fintech.platform.payment.application.port.in.PaymentView;
import com.fintech.platform.payment.application.port.out.RiskPort;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Fallback adapter used when risk checking is switched off (local development without
 * intelligence-service running). Deliberately explicit rather than implicit: a payment
 * system that silently skips risk checks because a bean is missing is a system that
 * will one day skip them in production.
 */
@Component
@ConditionalOnProperty(name = "payment.risk.enabled", havingValue = "false",
        matchIfMissing = true)
class AlwaysApproveRiskAdapter implements RiskPort {

    @Override
    public RiskDecision assess(PaymentView payment) {
        return RiskDecision.APPROVED;
    }
}
