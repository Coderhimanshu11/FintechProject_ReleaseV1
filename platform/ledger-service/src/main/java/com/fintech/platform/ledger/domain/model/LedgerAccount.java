package com.fintech.platform.ledger.domain.model;

import com.fintech.platform.ledger.domain.exception.AccountNotPostableException;
import com.fintech.platform.ledger.domain.exception.LedgerDomainException;

import java.time.Instant;
import java.util.Currency;
import java.util.Objects;
import java.util.UUID;

/**
 * Chart-of-accounts entry. Immutable configuration — the balance is a projection owned
 * by the posting process, never a field on the account.
 */
public record LedgerAccount(
        UUID id,
        String accountNumber,
        String ownerRef,
        AccountType type,
        Currency currency,
        AccountStatus status,
        boolean allowNegative,
        Instant createdAt
) {

    public LedgerAccount {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(accountNumber, "accountNumber");
        Objects.requireNonNull(ownerRef, "ownerRef");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(currency, "currency");
        Objects.requireNonNull(status, "status");
        Objects.requireNonNull(createdAt, "createdAt");
        if (accountNumber.isBlank()) {
            throw new LedgerDomainException("accountNumber must not be blank");
        }
    }

    /** Rejects postings against non-ACTIVE accounts or a mismatched currency. */
    public void ensurePostable(Currency postingCurrency) {
        if (status != AccountStatus.ACTIVE) {
            throw new AccountNotPostableException(
                    "Account %s is %s and cannot accept postings".formatted(accountNumber, status));
        }
        if (!currency.equals(postingCurrency)) {
            throw new AccountNotPostableException(
                    "Account %s is denominated in %s, posting is in %s"
                            .formatted(accountNumber, currency.getCurrencyCode(),
                                    postingCurrency.getCurrencyCode()));
        }
    }
}
