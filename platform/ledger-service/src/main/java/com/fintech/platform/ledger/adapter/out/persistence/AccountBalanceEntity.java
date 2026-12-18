package com.fintech.platform.ledger.adapter.out.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "account_balances")
class AccountBalanceEntity {

    @Id
    @Column(name = "account_id")
    private UUID accountId;

    @Column(name = "balance_minor", nullable = false)
    private long balanceMinor;

    @Column(name = "last_entry_id")
    private UUID lastEntryId;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected AccountBalanceEntity() {
    }

    AccountBalanceEntity(UUID accountId, long balanceMinor, UUID lastEntryId, Instant updatedAt) {
        this.accountId = accountId;
        this.balanceMinor = balanceMinor;
        this.lastEntryId = lastEntryId;
        this.updatedAt = updatedAt;
    }

    UUID getAccountId() {
        return accountId;
    }

    long getBalanceMinor() {
        return balanceMinor;
    }

    Instant getUpdatedAt() {
        return updatedAt;
    }

    void applyNewBalance(long newBalanceMinor, UUID entryId, Instant now) {
        this.balanceMinor = newBalanceMinor;
        this.lastEntryId = entryId;
        this.updatedAt = now;
    }
}
