package org.example.fintech.model.enums;

/** Why a document was uploaded; drives KYC and statement handling. */
public enum DocumentCategory {
    IDENTITY_PROOF,
    ADDRESS_PROOF,
    INCOME_PROOF,
    STATEMENT,
    OTHER
}
