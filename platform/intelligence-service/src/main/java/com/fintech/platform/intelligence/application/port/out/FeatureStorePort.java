package com.fintech.platform.intelligence.application.port.out;

import com.fintech.platform.intelligence.domain.model.AccountFeatures;

import java.time.Instant;
import java.util.UUID;

public interface FeatureStorePort {

    /** Single primary-key lookup — the whole reason feature building is asynchronous. */
    AccountFeatures load(UUID accountId, UUID counterpartyAccountId, Instant now);

    void recordPayment(UUID accountId, UUID counterpartyAccountId, long amountMinor,
                       Instant occurredAt);
}
