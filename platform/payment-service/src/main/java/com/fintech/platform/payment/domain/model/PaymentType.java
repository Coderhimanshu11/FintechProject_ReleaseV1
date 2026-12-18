package com.fintech.platform.payment.domain.model;

/**
 * Selects the double-entry shape. DEPOSIT/WITHDRAWAL post against the configured
 * suspense account (the external world); TRANSFER moves between customer accounts.
 */
public enum PaymentType {
    TRANSFER,
    DEPOSIT,
    WITHDRAWAL
}
