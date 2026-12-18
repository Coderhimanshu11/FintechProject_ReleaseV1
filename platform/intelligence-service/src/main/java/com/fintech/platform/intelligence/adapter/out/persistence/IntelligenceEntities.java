package com.fintech.platform.intelligence.adapter.out.persistence;

import com.fintech.platform.intelligence.domain.model.AccountFeatures;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.io.Serializable;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

@Entity
@Table(name = "account_features")
class AccountFeaturesEntity {

    @Id
    @Column(name = "account_id")
    private UUID accountId;

    @Column(name = "payments_last_hour", nullable = false)
    private int paymentsLastHour;

    @Column(name = "amount_last_hour_minor", nullable = false)
    private long amountLastHourMinor;

    @Column(name = "payments_last_day", nullable = false)
    private int paymentsLastDay;

    @Column(name = "amount_last_day_minor", nullable = false)
    private long amountLastDayMinor;

    @Column(name = "window_hour_started_at", nullable = false)
    private Instant windowHourStartedAt;

    @Column(name = "window_day_started_at", nullable = false)
    private Instant windowDayStartedAt;

    @Column(name = "lifetime_payments", nullable = false)
    private long lifetimePayments;

    @Column(name = "max_payment_minor", nullable = false)
    private long maxPaymentMinor;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected AccountFeaturesEntity() {
    }

    AccountFeaturesEntity(AccountFeatures features) {
        this.accountId = features.accountId();
        apply(features);
    }

    final void apply(AccountFeatures features) {
        this.paymentsLastHour = features.paymentsLastHour();
        this.amountLastHourMinor = features.amountLastHourMinor();
        this.paymentsLastDay = features.paymentsLastDay();
        this.amountLastDayMinor = features.amountLastDayMinor();
        this.windowHourStartedAt = features.windowHourStartedAt();
        this.windowDayStartedAt = features.windowDayStartedAt();
        this.lifetimePayments = features.lifetimePayments();
        this.maxPaymentMinor = features.maxPaymentMinor();
        this.updatedAt = features.updatedAt();
    }

    AccountFeatures toDomain(boolean knownCounterparty) {
        return new AccountFeatures(accountId, paymentsLastHour, amountLastHourMinor,
                paymentsLastDay, amountLastDayMinor, windowHourStartedAt, windowDayStartedAt,
                lifetimePayments, maxPaymentMinor, updatedAt, knownCounterparty);
    }
}

class CounterpartyId implements Serializable {

    private UUID accountId;
    private UUID counterpartyAccountId;

    protected CounterpartyId() {
    }

    CounterpartyId(UUID accountId, UUID counterpartyAccountId) {
        this.accountId = accountId;
        this.counterpartyAccountId = counterpartyAccountId;
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof CounterpartyId that)) {
            return false;
        }
        return Objects.equals(accountId, that.accountId)
                && Objects.equals(counterpartyAccountId, that.counterpartyAccountId);
    }

    @Override
    public int hashCode() {
        return Objects.hash(accountId, counterpartyAccountId);
    }
}

@Entity
@Table(name = "known_counterparties")
@IdClass(CounterpartyId.class)
class KnownCounterpartyEntity {

    @Id
    @Column(name = "account_id")
    private UUID accountId;

    @Id
    @Column(name = "counterparty_account_id")
    private UUID counterpartyAccountId;

    @Column(name = "first_seen_at", nullable = false)
    private Instant firstSeenAt;

    protected KnownCounterpartyEntity() {
    }

    KnownCounterpartyEntity(UUID accountId, UUID counterpartyAccountId, Instant firstSeenAt) {
        this.accountId = accountId;
        this.counterpartyAccountId = counterpartyAccountId;
        this.firstSeenAt = firstSeenAt;
    }
}

@Entity
@Table(name = "risk_assessments")
class RiskAssessmentEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "payment_id", nullable = false, unique = true)
    private UUID paymentId;

    @Column(name = "account_id", nullable = false)
    private UUID accountId;

    @Column(name = "amount_minor", nullable = false)
    private long amountMinor;

    @Column(nullable = false, length = 16)
    private String decision;

    @Column(nullable = false)
    private int score;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "triggered_rules", nullable = false)
    private String triggeredRules;

    @Column(name = "latency_ms", nullable = false)
    private long latencyMs;

    @Column(name = "evaluated_at", nullable = false)
    private Instant evaluatedAt;

    protected RiskAssessmentEntity() {
    }

    RiskAssessmentEntity(UUID paymentId, UUID accountId, long amountMinor, String decision,
                         int score, String triggeredRules, long latencyMs, Instant evaluatedAt) {
        this.paymentId = paymentId;
        this.accountId = accountId;
        this.amountMinor = amountMinor;
        this.decision = decision;
        this.score = score;
        this.triggeredRules = triggeredRules;
        this.latencyMs = latencyMs;
        this.evaluatedAt = evaluatedAt;
    }

    UUID getPaymentId() {
        return paymentId;
    }

    UUID getAccountId() {
        return accountId;
    }

    String getDecision() {
        return decision;
    }

    int getScore() {
        return score;
    }

    String getTriggeredRules() {
        return triggeredRules;
    }
}

@Entity
@Table(name = "processed_events")
class ProcessedEventEntity {

    @Id
    @Column(name = "event_id")
    private UUID eventId;

    @Column(nullable = false, length = 64)
    private String consumer;

    @Column(name = "processed_at", nullable = false)
    private Instant processedAt;

    protected ProcessedEventEntity() {
    }

    ProcessedEventEntity(UUID eventId, String consumer, Instant processedAt) {
        this.eventId = eventId;
        this.consumer = consumer;
        this.processedAt = processedAt;
    }
}
