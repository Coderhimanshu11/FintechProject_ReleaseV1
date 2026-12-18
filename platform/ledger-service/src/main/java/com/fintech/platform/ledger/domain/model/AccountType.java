package com.fintech.platform.ledger.domain.model;

/**
 * Chart-of-accounts classification. SUSPENSE accounts represent the external world
 * (cash-in/cash-out, loan funding) and are the only accounts expected to run negative.
 */
public enum AccountType {
    ASSET,
    LIABILITY,
    INCOME,
    EXPENSE,
    SUSPENSE
}
