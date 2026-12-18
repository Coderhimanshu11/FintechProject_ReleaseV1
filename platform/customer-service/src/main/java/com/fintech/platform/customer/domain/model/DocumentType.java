package com.fintech.platform.customer.domain.model;

import java.util.EnumSet;
import java.util.Set;

public enum DocumentType {
    ID_PROOF,
    ADDRESS_PROOF,
    INCOME_PROOF;

    /**
     * The minimum evidence set a customer must upload before KYC review. Income proof
     * is optional in v1 — it becomes required for credit products, which is a
     * credit-service rule, not a KYC one.
     */
    public static Set<DocumentType> requiredForReview() {
        return EnumSet.of(ID_PROOF, ADDRESS_PROOF);
    }
}
