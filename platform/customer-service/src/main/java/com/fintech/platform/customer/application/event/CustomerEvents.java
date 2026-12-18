package com.fintech.platform.customer.application.event;

import java.time.Instant;
import java.util.UUID;

/** Published on {@code fintech.kyc.v1}, key = customerId (per-customer ordering). */
public final class CustomerEvents {

    public static final String REGISTERED_TYPE = "customer.registered";
    public static final String KYC_VERIFIED_TYPE = "customer.kyc_verified";
    public static final String KYC_REJECTED_TYPE = "customer.kyc_rejected";
    public static final int VERSION = 1;

    private CustomerEvents() {
    }

    public record CustomerRegistered(UUID customerId, UUID userId, String countryCode,
                                     Instant occurredAt) {
    }

    /** Consumers (account opening, notifications, analytics) react to this. */
    public record KycVerified(UUID customerId, UUID userId, String countryCode,
                              long monthlyIncomeMinor, String decidedBy, Instant occurredAt) {
    }

    public record KycRejected(UUID customerId, UUID userId, String reason, String decidedBy,
                              Instant occurredAt) {
    }
}
