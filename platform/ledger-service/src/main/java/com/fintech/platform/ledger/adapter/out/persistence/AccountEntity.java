package com.fintech.platform.ledger.adapter.out.persistence;

import com.fintech.platform.ledger.domain.model.AccountStatus;
import com.fintech.platform.ledger.domain.model.AccountType;
import com.fintech.platform.ledger.domain.model.LedgerAccount;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.Currency;
import java.util.UUID;

@Entity
@Table(name = "ledger_accounts")
class AccountEntity {

    @Id
    private UUID id;

    @Column(name = "account_number", nullable = false, unique = true, length = 34)
    private String accountNumber;

    @Column(name = "owner_ref", nullable = false, length = 64)
    private String ownerRef;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private AccountType type;

    @Column(nullable = false, length = 3)
    private String currency;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private AccountStatus status;

    @Column(name = "allow_negative", nullable = false)
    private boolean allowNegative;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected AccountEntity() {
    }

    static AccountEntity fromDomain(LedgerAccount account) {
        AccountEntity entity = new AccountEntity();
        entity.id = account.id();
        entity.accountNumber = account.accountNumber();
        entity.ownerRef = account.ownerRef();
        entity.type = account.type();
        entity.currency = account.currency().getCurrencyCode();
        entity.status = account.status();
        entity.allowNegative = account.allowNegative();
        entity.createdAt = account.createdAt();
        return entity;
    }

    LedgerAccount toDomain() {
        return new LedgerAccount(id, accountNumber, ownerRef, type,
                Currency.getInstance(currency), status, allowNegative, createdAt);
    }

    UUID getId() {
        return id;
    }

    String getAccountNumber() {
        return accountNumber;
    }

    String getCurrency() {
        return currency;
    }
}
