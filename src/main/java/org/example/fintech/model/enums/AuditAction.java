package org.example.fintech.model.enums;

/**
 * Closed set of auditable actions. Using an enum instead of free-form strings
 * keeps the audit log queryable and makes every action discoverable in one place.
 */
public enum AuditAction {
    USER_REGISTERED,
    USER_LOGIN,
    USER_LOGIN_FAILED,
    PROFILE_UPDATED,
    PASSWORD_CHANGED,
    ACCOUNT_OPENED,
    DEPOSIT,
    WITHDRAWAL,
    TRANSFER,
    LOAN_DISBURSED,
    LOAN_EMI_PAID,
    CARD_ISSUED,
    CARD_FROZEN,
    CARD_UNFROZEN,
    CARD_CANCELLED,
    BENEFICIARY_ADDED,
    BENEFICIARY_REMOVED,
    DOCUMENT_UPLOADED,
    DOCUMENT_DELETED,
    NOTIFICATION_READ
}
