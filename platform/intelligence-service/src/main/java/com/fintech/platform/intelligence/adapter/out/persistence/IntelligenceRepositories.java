package com.fintech.platform.intelligence.adapter.out.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

interface AccountFeaturesJpaRepository extends JpaRepository<AccountFeaturesEntity, UUID> {
}

interface KnownCounterpartyJpaRepository
        extends JpaRepository<KnownCounterpartyEntity, CounterpartyId> {

    boolean existsByAccountIdAndCounterpartyAccountId(UUID accountId, UUID counterpartyAccountId);
}

interface RiskAssessmentJpaRepository extends JpaRepository<RiskAssessmentEntity, Long> {

    Optional<RiskAssessmentEntity> findByPaymentId(UUID paymentId);
}

interface ProcessedEventJpaRepository extends JpaRepository<ProcessedEventEntity, UUID> {
}
