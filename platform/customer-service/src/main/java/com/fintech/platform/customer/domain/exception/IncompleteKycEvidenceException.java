package com.fintech.platform.customer.domain.exception;

import com.fintech.platform.customer.domain.model.DocumentType;

import java.util.Set;

/** Carries exactly what is missing so the client can render an actionable checklist. */
public class IncompleteKycEvidenceException extends CustomerDomainException {

    private final Set<DocumentType> missing;

    public IncompleteKycEvidenceException(Set<DocumentType> missing) {
        super("Missing required documents: " + missing);
        this.missing = Set.copyOf(missing);
    }

    public Set<DocumentType> missing() {
        return missing;
    }
}
