package com.fintech.platform.intelligence.adapter.out.persistence;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fintech.platform.intelligence.application.port.out.AssessmentStorePort;
import com.fintech.platform.intelligence.application.port.out.FeatureStorePort;
import com.fintech.platform.intelligence.application.port.out.ProcessedEventPort;
import com.fintech.platform.intelligence.domain.model.AccountFeatures;
import com.fintech.platform.intelligence.domain.model.RiskAssessment;
import com.fintech.platform.intelligence.domain.model.RiskDecision;
import com.fintech.platform.intelligence.domain.model.RuleOutcome;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Component
class IntelligencePersistenceAdapter
        implements FeatureStorePort, AssessmentStorePort, ProcessedEventPort {

    private final AccountFeaturesJpaRepository features;
    private final KnownCounterpartyJpaRepository counterparties;
    private final RiskAssessmentJpaRepository assessments;
    private final ProcessedEventJpaRepository processedEvents;
    private final ObjectMapper objectMapper;

    IntelligencePersistenceAdapter(AccountFeaturesJpaRepository features,
                                   KnownCounterpartyJpaRepository counterparties,
                                   RiskAssessmentJpaRepository assessments,
                                   ProcessedEventJpaRepository processedEvents,
                                   ObjectMapper objectMapper) {
        this.features = features;
        this.counterparties = counterparties;
        this.assessments = assessments;
        this.processedEvents = processedEvents;
        this.objectMapper = objectMapper;
    }

    // --- FeatureStorePort ---

    @Override
    public AccountFeatures load(UUID accountId, UUID counterpartyAccountId, Instant now) {
        boolean known = counterpartyAccountId != null
                && counterparties.existsByAccountIdAndCounterpartyAccountId(accountId,
                counterpartyAccountId);
        return features.findById(accountId)
                .map(entity -> entity.toDomain(known).withWindowsRolledOverAt(now))
                .orElseGet(() -> AccountFeatures.empty(accountId, now).withKnownCounterparty(known));
    }

    @Override
    @Transactional
    public void recordPayment(UUID accountId, UUID counterpartyAccountId, long amountMinor,
                              Instant occurredAt) {
        AccountFeaturesEntity entity = features.findById(accountId).orElse(null);
        AccountFeatures current = entity != null
                ? entity.toDomain(false)
                : AccountFeatures.empty(accountId, occurredAt);
        AccountFeatures updated = current.withPaymentObserved(amountMinor, occurredAt);

        if (entity == null) {
            features.save(new AccountFeaturesEntity(updated));
        } else {
            entity.apply(updated);
        }
        if (counterpartyAccountId != null
                && !counterparties.existsByAccountIdAndCounterpartyAccountId(accountId,
                counterpartyAccountId)) {
            counterparties.save(new KnownCounterpartyEntity(accountId, counterpartyAccountId,
                    occurredAt));
        }
    }

    // --- AssessmentStorePort ---

    @Override
    public Optional<RiskAssessment> findByPaymentId(UUID paymentId) {
        return assessments.findByPaymentId(paymentId).map(entity -> new RiskAssessment(
                entity.getPaymentId(), entity.getAccountId(),
                RiskDecision.valueOf(entity.getDecision()), entity.getScore(),
                readRules(entity.getTriggeredRules())));
    }

    @Override
    @Transactional
    public void save(RiskAssessment assessment, long amountMinor, long latencyMillis,
                     Instant now) {
        assessments.save(new RiskAssessmentEntity(assessment.paymentId(), assessment.accountId(),
                amountMinor, assessment.decision().name(), assessment.score(),
                writeRules(assessment.triggeredRules()), latencyMillis, now));
    }

    // --- ProcessedEventPort ---

    /**
     * Runs in its own transaction so the claim survives independently of the handler's
     * outcome, and so a conflicting claim cannot poison the caller's transaction.
     */
    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean claim(UUID eventId, String consumer, Instant now) {
        if (processedEvents.existsById(eventId)) {
            return false;
        }
        try {
            processedEvents.saveAndFlush(new ProcessedEventEntity(eventId, consumer, now));
            return true;
        } catch (DataIntegrityViolationException e) {
            return false; // concurrent delivery won the race
        }
    }

    private String writeRules(List<RuleOutcome> rules) {
        try {
            return objectMapper.writeValueAsString(rules);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Failed to serialize rule outcomes", e);
        }
    }

    private List<RuleOutcome> readRules(String json) {
        try {
            return objectMapper.readValue(json, new TypeReference<List<RuleOutcome>>() {
            });
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Failed to deserialize rule outcomes", e);
        }
    }
}
