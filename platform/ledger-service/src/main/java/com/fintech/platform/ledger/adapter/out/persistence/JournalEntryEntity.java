package com.fintech.platform.ledger.adapter.out.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "journal_entries")
class JournalEntryEntity {

    @Id
    private UUID id;

    @Column(name = "entry_ref", nullable = false, length = 64)
    private String entryRef;

    @Column(name = "idempotency_key", length = 100)
    private String idempotencyKey;

    @Column(name = "source_service", nullable = false, length = 32)
    private String sourceService;

    @Column(length = 255)
    private String description;

    @Column(name = "posted_at", nullable = false)
    private Instant postedAt;

    protected JournalEntryEntity() {
    }

    JournalEntryEntity(UUID id, String entryRef, String idempotencyKey,
                       String sourceService, String description, Instant postedAt) {
        this.id = id;
        this.entryRef = entryRef;
        this.idempotencyKey = idempotencyKey;
        this.sourceService = sourceService;
        this.description = description;
        this.postedAt = postedAt;
    }

    UUID getId() {
        return id;
    }

    String getEntryRef() {
        return entryRef;
    }

    Instant getPostedAt() {
        return postedAt;
    }
}
