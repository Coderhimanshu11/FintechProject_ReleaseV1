package com.fintech.platform.intelligence.application.port.in;

import com.fintech.platform.intelligence.domain.model.RiskAssessment;
import com.fintech.platform.intelligence.domain.model.RiskRequest;

public interface AssessRiskUseCase {

    /** Replaying the same paymentId returns the stored decision rather than re-scoring. */
    RiskAssessment assess(RiskRequest request);
}
