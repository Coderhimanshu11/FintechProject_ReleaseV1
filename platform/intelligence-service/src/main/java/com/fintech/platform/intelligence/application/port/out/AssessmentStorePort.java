package com.fintech.platform.intelligence.application.port.out;

import com.fintech.platform.intelligence.domain.model.RiskAssessment;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface AssessmentStorePort {

    Optional<RiskAssessment> findByPaymentId(UUID paymentId);

    /** Persists the audit trail: decision, score, and the rules that produced it. */
    void save(RiskAssessment assessment, long amountMinor, long latencyMillis, Instant now);
}
