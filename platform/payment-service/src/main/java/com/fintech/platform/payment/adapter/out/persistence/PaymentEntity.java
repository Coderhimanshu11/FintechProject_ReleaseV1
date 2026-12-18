package com.fintech.platform.payment.adapter.out.persistence;

import com.fintech.platform.payment.application.port.in.PaymentView;
import com.fintech.platform.payment.domain.model.PaymentStatus;
import com.fintech.platform.payment.domain.model.PaymentType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "payments")
class PaymentEntity {

    @Id
    private UUID id;

    @Column(name = "client_idempotency_key", nullable = false, unique = true, length = 100)
    private String clientIdempotencyKey;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private PaymentType type;

    @Column(name = "source_account_id")
    private UUID sourceAccountId;

    @Column(name = "destination_account_id")
    private UUID destinationAccountId;

    @Column(name = "amount_minor", nullable = false)
    private long amountMinor;

    @Column(nullable = false, length = 3)
    private String currency;

    @Column(length = 255)
    private String description;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private PaymentStatus status;

    @Column(name = "failure_reason", length = 64)
    private String failureReason;

    @Column(name = "ledger_entry_id")
    private UUID ledgerEntryId;

    @Column(name = "requested_by", nullable = false, length = 64)
    private String requestedBy;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Column(nullable = false)
    private long version;

    protected PaymentEntity() {
    }

    PaymentEntity(UUID id, String clientIdempotencyKey, PaymentType type, UUID sourceAccountId,
                  UUID destinationAccountId, long amountMinor, String currency, String description,
                  String requestedBy, Instant now) {
        this.id = id;
        this.clientIdempotencyKey = clientIdempotencyKey;
        this.type = type;
        this.sourceAccountId = sourceAccountId;
        this.destinationAccountId = destinationAccountId;
        this.amountMinor = amountMinor;
        this.currency = currency;
        this.description = description;
        this.status = PaymentStatus.RECEIVED;
        this.requestedBy = requestedBy;
        this.createdAt = now;
        this.updatedAt = now;
        this.version = 0;
    }

    PaymentView toView() {
        return new PaymentView(id, clientIdempotencyKey, type, sourceAccountId,
                destinationAccountId, amountMinor, currency, description, status,
                failureReason, ledgerEntryId, requestedBy, createdAt, updatedAt);
    }
}
