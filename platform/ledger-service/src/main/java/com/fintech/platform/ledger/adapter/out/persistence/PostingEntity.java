package com.fintech.platform.ledger.adapter.out.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "postings")
class PostingEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "journal_entry_id", nullable = false)
    private UUID journalEntryId;

    @Column(name = "account_id", nullable = false)
    private UUID accountId;

    @Column(nullable = false, length = 1)
    private String direction;

    @Column(name = "amount_minor", nullable = false)
    private long amountMinor;

    @Column(nullable = false, length = 3)
    private String currency;

    @Column(name = "resulting_balance_minor", nullable = false)
    private long resultingBalanceMinor;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected PostingEntity() {
    }

    PostingEntity(UUID journalEntryId, UUID accountId, String direction, long amountMinor,
                  String currency, long resultingBalanceMinor, Instant createdAt) {
        this.journalEntryId = journalEntryId;
        this.accountId = accountId;
        this.direction = direction;
        this.amountMinor = amountMinor;
        this.currency = currency;
        this.resultingBalanceMinor = resultingBalanceMinor;
        this.createdAt = createdAt;
    }

    UUID getAccountId() {
        return accountId;
    }

    String getDirection() {
        return direction;
    }

    long getAmountMinor() {
        return amountMinor;
    }

    String getCurrency() {
        return currency;
    }

    long getResultingBalanceMinor() {
        return resultingBalanceMinor;
    }
}
