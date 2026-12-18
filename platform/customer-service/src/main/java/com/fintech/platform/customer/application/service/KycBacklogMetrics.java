package com.fintech.platform.customer.application.service;

import com.fintech.platform.customer.application.port.out.CustomerStorePort;
import com.fintech.platform.customer.domain.model.KycStatus;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;

/**
 * Exposes the review backlog. A growing queue is an ops problem, not a code failure —
 * and the on-call needs to see it either way (design §14-17).
 */
@Component
class KycBacklogMetrics {

    KycBacklogMetrics(CustomerStorePort store, MeterRegistry meterRegistry) {
        Gauge.builder("kyc_pending_review", store,
                        s -> s.countByKycStatus(KycStatus.PENDING_REVIEW))
                .description("Customers awaiting a KYC decision")
                .register(meterRegistry);
    }
}
