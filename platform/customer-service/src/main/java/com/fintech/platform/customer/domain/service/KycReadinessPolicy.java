package com.fintech.platform.customer.domain.service;

import com.fintech.platform.customer.domain.exception.IncompleteKycEvidenceException;
import com.fintech.platform.customer.domain.model.DocumentType;

import java.util.EnumSet;
import java.util.Set;

/**
 * Decides whether a customer has uploaded enough evidence to enter review. Pure domain
 * rule: no storage, no database, no framework — so the regulatory checklist is
 * testable in isolation and reviewable by a non-engineer.
 */
public final class KycReadinessPolicy {

    public void ensureReadyForReview(Set<DocumentType> uploadedTypes) {
        Set<DocumentType> missing = EnumSet.copyOf(DocumentType.requiredForReview());
        missing.removeAll(uploadedTypes);
        if (!missing.isEmpty()) {
            throw new IncompleteKycEvidenceException(missing);
        }
    }
}
