package com.fintech.platform.credit.adapter.out.persistence;

import com.fintech.platform.credit.domain.model.CardStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/**
 * A card instrument over a credit line.
 *
 * <p>There is no PAN field, and there never will be one. Only an issuer token and the
 * fragments a UI needs to render a card row — which is what keeps this database, its
 * backups, and its logs outside PCI DSS scope entirely.
 *
 * <p>{@code toString} is deliberately not generated: an accidental
 * {@code log.info("card {}", entity)} must not be able to print the token.
 */
@Entity
@Table(name = "cards")
class CardEntity {

    @Id
    private UUID id;

    @Column(name = "line_id", nullable = false, updatable = false)
    private UUID lineId;

    @Column(name = "customer_id", nullable = false, updatable = false)
    private UUID customerId;

    @Column(nullable = false, updatable = false, length = 64)
    private String token;

    @Column(name = "last_four", nullable = false, updatable = false, length = 4)
    private String lastFour;

    @Column(nullable = false, updatable = false, length = 8)
    private String bin;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private CardStatus status;

    @Column(name = "expiry_month", nullable = false, updatable = false)
    private int expiryMonth;

    @Column(name = "expiry_year", nullable = false, updatable = false)
    private int expiryYear;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected CardEntity() {
        // JPA
    }

    CardEntity(UUID id, UUID lineId, UUID customerId, String token, String lastFour, String bin,
               int expiryMonth, int expiryYear, Instant now) {
        this.id = id;
        this.lineId = lineId;
        this.customerId = customerId;
        this.token = token;
        this.lastFour = lastFour;
        this.bin = bin;
        this.status = CardStatus.REQUESTED;
        this.expiryMonth = expiryMonth;
        this.expiryYear = expiryYear;
        this.createdAt = now;
        this.updatedAt = now;
    }

    @Override
    public String toString() {
        // Never the token, never the BIN in full.
        return "CardEntity[id=" + id + ", lastFour=" + lastFour + ", status=" + status + "]";
    }
}
